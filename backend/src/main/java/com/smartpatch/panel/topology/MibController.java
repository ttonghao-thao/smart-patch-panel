package com.smartpatch.panel.topology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.snmp.MibPolicy;
import com.smartpatch.panel.service.OperationsQuery;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/nms/mib")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class MibController {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final com.smartpatch.panel.nms.NmsOperationAuditService audit;
    private static final String ADMIN="hasAnyRole('SUPER_ADMIN','ADMIN')";

    @GetMapping("/customers")
    @PreAuthorize(ADMIN)
    public List<Map<String,Object>> customers() {
        return jdbc.queryForList("select id,customer_code,customer_name from nms_customers where status='ACTIVE' order by customer_name");
    }

    @GetMapping("/switches/{id}")
    public Map<String,Object> capabilities(@PathVariable long id) {
        var row=jdbc.queryForList("""
            select sw.id,sw.customer_id,sw.sys_name,sw.sys_descr,sw.sys_object_id,sw.mgmt_ip,
                sw.last_poll_time,sw.last_poll_diagnostic,sw.collection_status,sw.mib_profile_id,
                coalesce(sw.mib_policy,p.capability_json->'standardMib')::text policy,
                sw.mib_policy is null inherited,m.sampled_at,
                m.metrics->>'coverage' coverage,m.metrics->>'fdbRange' ranges,
                (select jsonb_object_agg(domain,seen)::text from (
                    select c.key domain,max(r.sampled_at) seen from
                        (select sampled_at,metrics from switch_metrics where switch_id=sw.id order by sampled_at desc limit 48) r
                    cross join lateral jsonb_each(r.metrics->'coverage') c
                    where c.value->>'coverageComplete'='true' group by c.key
                ) success) recent_success,
                m.metrics->>'unmappedLldp' unmapped,
                m.metrics->>'excludedFdb' excluded_fdb,
                m.metrics->>'interfaces' interfaces,
                m.metrics->>'lldpEnabled' enabled_caps,m.metrics->>'ticks' ticks,
                m.metrics->>'agentTimeReset' agent_reset,m.metrics->>'agentChanged' agent_changed,
                (select metrics->>'entities' from switch_metrics where switch_id=sw.id and metrics->>'entities'<>'{}'
                    order by sampled_at desc limit 1) entities,
                (select metrics->>'addresses' from switch_metrics where switch_id=sw.id and metrics->>'addresses'<>'{}'
                    order by sampled_at desc limit 1) addresses,
                (select metrics->>'bridgeMac' from switch_metrics where switch_id=sw.id and metrics->>'bridgeMac' is not null
                    order by sampled_at desc limit 1) bridge_mac
            from nms_switches sw left join nms_mib_profiles p on p.id=sw.mib_profile_id and p.status='ACTIVE'
            left join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sw.last_successful_poll_at
            where sw.id=?
            """,id).stream().findFirst().orElseThrow(()->AccessController.bad("交换机不存在"));
        row.put("policy",MibPolicy.parse(row.get("policy")));
        return row;
    }

    public record Settings(Long customerId,MibPolicy policy) {}

    @PutMapping("/switches/{id}")
    @PreAuthorize(ADMIN)
    @Transactional
    public void configure(@PathVariable long id,@RequestBody Settings settings,java.security.Principal actor) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject(
            "select pg_try_advisory_xact_lock(hashtextextended('spp-snmp:' || cast(? as text), 0))",Boolean.class,id)))
            throw AccessController.conflict("设备采集中，请稍后再试");
        if (settings.policy()!=null && !settings.policy().gateway().isEmpty() && !jdbc.queryForList("""
            select 1 from access_sources a join nms_switches s on host(a.host)=s.mgmt_ip
            where a.enabled and a.protocol='IP' and s.id=?
            """,id).isEmpty()) throw AccessController.conflict("请先停用相同管理地址的接入设备网关采集");
        if (jdbc.update("""
            update nms_switches set mib_policy=?::jsonb,customer_id=coalesce(customer_id,?),
                inventory_at=null,discovery_at=null,recheck_at=now(),collection_status='UNKNOWN',last_successful_poll_at=null
            where id=? and (?::bigint is null or ((customer_id is null or customer_id=?)
                and exists(select 1 from nms_customers where id=? and status='ACTIVE')))
            """,settings.policy()==null?null:mapper.valueToTree(settings.policy()).toString(),settings.customerId(),id,
                settings.customerId(),settings.customerId(),settings.customerId())!=1)
            throw AccessController.conflict("交换机或客户无效，不能覆盖现有客户归属");
        audit.log(actor.getName(),"MIB_POLICY","SWITCH",id,settings,"SUCCESS","更新标准 MIB 采集策略");
    }

    @GetMapping("/port")
    public List<Map<String,Object>> port(@RequestParam(required=false) Long pointId,
                                         @RequestParam(required=false) Long devicePortId) {
        if ((pointId==null)==(devicePortId==null)) throw AccessController.bad("请指定一个信息点或端口");
        return jdbc.queryForList("""
            select a.id device_port_id,a.port_name,l.location,l.expected_mac,l.plan_version,l.info_point_id,l.planned_link_id,
                h.evidence->>'rfid' rfid,h.status health,sw.id switch_id,sw.mgmt_ip,sw.collection_status,
                sp.if_name,sp.if_index,sp.binding_method,sp.admin_status,sp.oper_status,sp.mac_count,
                coalesce(m.metrics->'highSpeed'->>sp.if_index::text,sp.speed_mbps::text) speed,
                m.metrics->'interfaces'->>sp.if_index::text attributes,m.metrics->'neighbors'->>sp.if_index::text neighbors,
                m.metrics->>'coverage' coverage,sp.last_poll_time observed_at,
                (sw.online_status='ONLINE' and sw.last_successful_poll_at=sp.last_poll_time and sw.collection_status='COMPLETE'
                 and sp.last_poll_time between now()-make_interval(secs=>2*coalesce(sw.poll_seconds,300)) and now()
                 and (l.plan_version is null or sp.last_poll_time>=l.plan_version)) fresh
            from ports a left join link_endpoints l on l.port_a_id=a.id
            left join link_health_states h on h.planned_link_id=l.planned_link_id and h.plan_version=l.plan_version
                and h.computed_at between now()-interval '1 minute' and now()
            left join nms_switches sw on sw.device_id=a.device_id
            left join nms_switch_ports sp on sp.switch_id=sw.id and sp.device_port_id=a.id and sp.status<>'STALE'
            left join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sp.last_poll_time
            where l.info_point_id=? or a.id=? or l.port_b_id=?
            order by l.planned_link_id nulls last limit 1
            """,pointId,devicePortId,devicePortId);
    }

    @GetMapping("/observations")
    public Map<String,Object> observations(@RequestParam(required=false) Long devicePortId,
            @RequestParam(defaultValue="") String ip,@RequestParam(defaultValue="false") boolean history,
            @RequestParam(defaultValue="1") int current,@RequestParam(defaultValue="20") int size) {
        var query=new OperationsQuery().equal("f.device_port_id",devicePortId);
        if (!ip.isBlank()) {
            boolean valid=ip.matches("[0-9]{1,3}([.][0-9]{1,3}){3}")
                && Arrays.stream(ip.split("[.]")).allMatch(part->Integer.parseInt(part)<=255);
            if (ip.contains(":") && ip.matches("[0-9A-Fa-f:.]{3,45}")) {
                try { java.net.InetAddress.getByName(ip); valid=true; }
                catch(java.net.UnknownHostException invalid) { valid=false; }
            }
            if (!valid) throw AccessController.bad("请输入有效 IP 地址");
            query.and("host(?::inet)=any(string_to_array(f.endpoint_ips,', '))",ip);
            query.and("f.mac_address in (select mac from mib_neighbors where ip=?::inet)",ip);
        } else if(devicePortId==null) throw AccessController.bad("请指定端口或 IP");
        if (!history) query.and("f.snapshot_time=sw.last_successful_poll_at and f.snapshot_time>now()-make_interval(secs=>2*coalesce(sw.poll_seconds,300)) and sw.online_status='ONLINE'");
        return query.page(jdbc,"""
            f.*,sw.mgmt_ip switch_mgmt_ip,sw.switch_name,sp.if_name,l.location,l.info_point_id,
            coalesce((select string_agg(distinct d.mode,', ') from access_devices d
                where d.point_id=l.info_point_id and not d.archived),'未知') registered_mode,
            case when f.snapshot_time<>sw.last_successful_poll_at or sw.collection_status<>'COMPLETE'
                or f.snapshot_time<now()-make_interval(secs=>2*coalesce(sw.poll_seconds,300))
                or sw.online_status<>'ONLINE' or sw.last_successful_poll_at is null then '历史或不完整'
                when f.fdb_status is distinct from 3 then '状态未知'
                when l.plan_version is null then '未关联有效规划'
                when l.expected_mac<>'' and l.expected_mac<>replace(upper(f.mac_address),':','') then '登记差异，待复核'
                when sp.device_port_id is null or sp.device_port_id is distinct from f.device_port_id then '未绑定'
                when sp.mac_count>1 or m.metrics->'neighbors'->sp.if_index::text is not null
                    or exists(select 1 from nms_mac_policies p where p.device_port_id=f.device_port_id
                        and p.status='ACTIVE' and p.port_role in ('UPLINK','DOWNSTREAM','IP_PHONE','AP_BRIDGE','AP_TUNNEL'))
                    then '可能间接接入'
                when sp.oper_status='UP' and l.planned_link_id is not null then '候选直连' else '未知' end attachment
            ""","""
            from mib_endpoint_evidence f join nms_switches sw on sw.id=f.switch_id
            left join nms_switch_ports sp on sp.id=f.switch_port_id
            left join switch_metrics m on m.switch_id=f.switch_id and m.sampled_at=f.snapshot_time
            left join link_endpoints l on l.port_a_id=f.device_port_id and l.plan_version<=f.snapshot_time
            ""","f.snapshot_time desc,f.id desc",current,size,100);
    }
}
