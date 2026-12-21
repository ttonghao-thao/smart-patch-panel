package com.smartpatch.panel.topology;

import java.security.Principal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/nms/access")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AccessController {
    private static final String ADMIN = "hasAnyRole('SUPER_ADMIN','ADMIN')";
    private final JdbcTemplate jdbc;
    private final AccessPolling polling;

    @GetMapping("/assets")
    @PreAuthorize(ADMIN)
    public List<Map<String,Object>> assets(@RequestParam(defaultValue="") String keyword,
                                          @RequestParam(required=false) Long current) {
        return jdbc.queryForList("""
            select a.* from access_assets a where a.status='ACTIVE' and
                (a.id=? or (strpos(lower(a.device_id),lower(?))>0 and
                    not exists(select from access_devices d where d.asset_id=a.id)))
            order by (a.id=? ) desc,a.device_id limit 100
            """, current, keyword.trim(), current);
    }

    @GetMapping
    public List<Map<String,Object>> devices(@RequestParam(required=false) Long pointId) {
        return jdbc.queryForList("""
            select d.id,d.code,d.name,d.asset_id,d.asset_code,d.type_code,d.mode,d.forwarding_mode,d.brand,d.model,d.ip,
                array_to_string(d.macs,',') macs,d.parent_id,d.point_id,d.manager_id,d.interface_name,d.version,
                t.point_id root_point,t.point_code,t.switch_code,t.port_name,array_to_string(t.names,' → ') path,
                t.link_id,t.port_a_id,t.port_b_id,host(s.host) host,s.protocol,s.period_seconds,s.enabled,s.watch_mac,s.customer_id,s.mib_policy::text mib_policy,s.coverage::text coverage,
                (select id from access_jobs where device_id=d.id order by id desc limit 1) job_id,
                (select state from access_jobs where device_id=d.id order by id desc limit 1) job_state,
                s.last_attempt,s.last_success,case when not s.enabled then 'DISABLED'
                    when s.last_success<now()-make_interval(secs=>2*s.period_seconds) and s.state='READY'
                    then 'STALE' else s.state end state,
                case when s.enabled and s.state='READY' and s.last_success>=now()-make_interval(secs=>2*s.period_seconds)
                    then s.samples::text end samples
            from access_inventory d join access_tree t on t.id=d.id left join access_sources s on s.device_id=d.id
            where (?::bigint is null or t.point_id=?) order by t.path
            """,pointId,pointId);
    }

    @org.springframework.beans.factory.annotation.Value("${app.nms.snmp.fixed-delay-ms:300000}")
    long period=300000;

    @GetMapping("/points")
    public List<Map<String,Object>> pointSummary(@RequestParam List<Long> ids) {
        if (ids.isEmpty() || ids.size()>500) throw bad("请一次选择 1 至 500 个信息点");
        return new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc).queryForList("""
            select i.id,a.direct,a.direct_ip,a.direct_macs,a.downstream,o.last_poll_time,o.mac_count,
                case when o.id is null then null else (
                    select string_agg(distinct m.mac_address,', ' order by m.mac_address)
                    from nms_mac_snapshots m where m.switch_port_id=o.id and m.device_port_id=l.port_a_id
                        and m.snapshot_time=o.last_poll_time and m.source='SNMP'
                ) end observed_macs
            from info_points i left join link_endpoints l on l.info_point_id=i.id
            left join link_port_observations o on o.device_port_id=l.port_a_id and o.last_poll_time>=l.plan_version
                and o.last_poll_time between now()-2*coalesce(o.poll_seconds*1000,:period)*interval '1 millisecond' and now()
            left join (
                select t.point_id,max(d.name) filter(where d.parent_id is null) direct,
                    max(d.ip) filter(where d.parent_id is null) direct_ip,
                    max(array_to_string(d.macs,',')) filter(where d.parent_id is null) direct_macs,
                    count(distinct d.id) filter(where d.parent_id is not null and d.mode='TERMINAL') downstream
                from access_tree t join access_inventory d on d.id=t.id where t.point_id in (:ids) group by t.point_id
            ) a on a.point_id=i.id
            where i.id in (:ids)
            """,Map.of("ids",ids,"period",period));
    }

    @GetMapping("/events")
    public List<Map<String,Object>> events(@RequestParam(defaultValue="0") long before,
                                           @RequestParam(defaultValue="") String keyword,
                                           @RequestParam(required=false) Long pointId) {
        return jdbc.queryForList("""
            select id,at_time,kind,identity,previous_value,current_value,actor,context::text context
            from access_events e where (?=0 or id<?) and strpos(lower(to_jsonb(e)::text),lower(?))>0
                and (?::bigint is null or ?::text in (context->>'point_id',context#>>'{before,point_id}',
                    case when kind in ('REGISTER','CHANGE','ARCHIVE') then current_value::jsonb->>'point_id' end))
            order by id desc limit 100
            """,before,before,keyword.trim(),pointId,pointId);
    }

    public record Device(Long id, Long version, String code, String name, String typeCode, String mode,
                         String brand, String model, String ip, String macs, Long assetId, Long pointId,
                         Long parentId, Long managerId, String interfaceName, String reason, boolean archived, String forwardingMode) {}

    static String addresses(String raw) {
        var values = new LinkedHashSet<String>();
        for (String part : Objects.toString(raw,"").split("[,，\\s]+")) {
            if (part.isEmpty()) continue;
            String value = part.replaceAll("[.:-]","").toUpperCase(Locale.ROOT);
            if (!value.matches("[0-9A-F]{12}([0-9A-F]{4})?") || value.matches("0+"))
                throw bad("请填写有效 MAC 或设备标识，多项用逗号分隔");
            values.add(value);
        }
        return String.join(",",values);
    }

    @PostMapping
    @Transactional
    @PreAuthorize(ADMIN)
    public Map<String,Long> save(@RequestBody Device d, Principal user) {
        if (blank(d.code()) || blank(d.name()) || blank(d.reason()) || blank(d.mode())
            || !Set.of("UNKNOWN","TERMINAL","PHONE","BRIDGE","TUNNEL","NAT","SWITCH","AC","AP").contains(d.mode())
            || d.pointId()!=null && d.parentId()!=null || d.id()==null && d.archived())
            throw bad("请核对编码、名称、模式和变更原因，信息点与上级设备只能选择一项");
        jdbc.execute("lock table access_devices in share row exclusive mode");
        if (d.id()!=null && !exists("select 1 from access_devices where id=? and version=? and not archived",d.id(),d.version()))
            throw conflict("记录已变化，请刷新");
        if (d.archived() && exists("select 1 from access_devices where not archived and ? in (parent_id,manager_id)",d.id()))
            throw conflict("请先解除下级设备和管理关系");
        for (Long parent : Arrays.asList(d.parentId(),d.managerId())) {
            if (parent==null) continue;
            if (!exists("select 1 from access_devices where id=? and not archived",parent)
                || d.id()!=null && exists("""
                    with recursive ancestors(id) as (
                        select ?::bigint union
                        select unnest(array[parent_id,manager_id]) from access_devices join ancestors using(id)
                    ) select 1 from ancestors where id=?
                    """,parent,d.id())) throw conflict("上级不存在、已归档或形成循环");
        }
        if (d.pointId()!=null && !exists("select 1 from info_points where id=? and status='ACTIVE'",d.pointId()))
            throw bad("信息点不存在或已停用");
        String type = d.typeCode(), brand = d.brand(), model = d.model(), ip = d.ip();
        if (d.assetId()!=null && !d.archived()) {
            var asset = jdbc.queryForList("select * from access_assets where id=? and status='ACTIVE'",d.assetId())
                .stream().findFirst().orElseThrow(() -> bad("资产不存在或已停用"));
            type = (String)asset.get("device_type");
            brand = (String)asset.get("brand");
            model = (String)asset.get("model");
            ip = (String)asset.get("ip_address");
        }
        if (d.forwardingMode()!=null && !Set.of("UNKNOWN","BRIDGE","TUNNEL","NAT").contains(d.forwardingMode()))
            throw bad("请选择有效的转发模式");
        if (!d.archived()) {
            if (!blank(type) && !exists("""
                select from device_types where code=? and (enabled and supports_access or exists(
                    select from access_inventory where id=? and type_code=? and asset_id is not distinct from ?))
                """,type,d.id(),type,d.assetId())) throw bad("该类型已停用或不允许登记接入");
            checkCapability(d.id(),d.parentId(),false);
            checkCapability(d.id(),d.managerId(),true);
        }
        if (exists("""
            select 1 from access_devices where id is distinct from ? and
                (code=? or asset_id=? or (not archived and point_id=?))
            """,d.id(),d.code().trim(),d.assetId(),d.pointId()))
            throw conflict("编码、资产或信息点已被占用，请先核对原关系");
        Long id = d.id()==null ? jdbc.queryForObject("select nextval('access_devices_id_seq')",Long.class) : d.id();
        String statement = d.id()==null ? """
            insert into access_devices(code,name,type_code,mode,brand,model,ip,macs,asset_id,point_id,
                parent_id,manager_id,interface_name,changed_by,reason,archived,forwarding_mode,id)
            values(?,?,nullif(?,''),?,?,?,?,string_to_array(?,','),?,?,?,?,?,?,?,?,?,?)
            """ : """
            update access_devices set code=?,name=?,type_code=nullif(?,''),mode=?,brand=?,model=?,ip=?,
                macs=string_to_array(?,','),asset_id=?,point_id=?,parent_id=?,manager_id=?,interface_name=?,
                changed_by=?,reason=?,archived=?,forwarding_mode=coalesce(?,forwarding_mode) where id=?
            """;
        jdbc.update(statement,d.code().trim(),d.name().trim(),type,d.mode(),brand,model,ip,
            addresses(d.macs()),d.assetId(),d.pointId(),d.parentId(),d.managerId(),d.interfaceName(),
            user.getName(),d.reason(),d.archived(),d.forwardingMode(),id);
        if (d.archived()) jdbc.update("delete from access_sources where device_id=?",id);
        return Map.of("id",id);
    }

    private void checkCapability(Long id, Long target, boolean manager) {
        if (target!=null && exists("""
            select from access_inventory a join device_types t on t.code=a.type_code
            where a.id=? and not (case when ? then t.supports_management else t.supports_downstream end)
            and not exists(select from access_devices where id=? and (case when ? then manager_id else parent_id end)=?)
            """,target,manager,id,manager,target))
            throw bad(manager ? "该设备类型不支持管理其他设备" : "该设备类型不支持下挂设备");
    }

    @PostMapping("/{id}/source")
    @PreAuthorize(ADMIN)
    @Transactional
    public void configure(@PathVariable long id, @RequestBody AccessPolling.Config config, Principal user) {
        polling.configure(id,config,user.getName());
    }

    @PostMapping("/{id}/poll")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String,Object> poll(@PathVariable long id, Principal user) {
        var jobs=jdbc.queryForList("""
            insert into access_jobs(device_id,revision,actor)
            select device_id,revision,? from access_sources where device_id=? and enabled
            on conflict do nothing returning id,state
            """,user.getName(),id);
        if (jobs.isEmpty()) throw conflict("请检查采集配置是否启用或已有任务执行中");
        return jobs.get(0);
    }

    @GetMapping("/jobs/{id}")
    public Map<String,Object> job(@PathVariable long id) {
        return jdbc.queryForList("select * from access_jobs where id=?",id).stream()
            .findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"采集任务不存在"));
    }

    private boolean exists(String query,Object... args) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists("+query+")",Boolean.class,args));
    }
    private static boolean blank(String value) { return value==null || value.isBlank(); }
    static ResponseStatusException bad(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason); }
    static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT,reason); }
}
