package com.smartpatch.panel.topology;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.snmp.*;
import com.smartpatch.panel.service.MonitorAlerts;
import com.smartpatch.panel.service.vct.VctCredentialCipher;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@lombok.extern.slf4j.Slf4j
public class AccessPolling {
    private final JdbcTemplate jdbc;
    private final NmsSnmpSwitchCollector snmp;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;
    private final MonitorAlerts alerts;
    private final VctCredentialCipher cipher;
    @Value("${APP_CAPWAP_HOST:}")
    private String legacyHost;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();

    public AccessPolling(JdbcTemplate jdbc,NmsSnmpSwitchCollector snmp,ObjectMapper mapper,TransactionTemplate tx,MonitorAlerts alerts,
                         @Value("${APP_ACCESS_CREDENTIAL_KEY:}") String key) {
        this.jdbc=jdbc;
        this.snmp=snmp;
        this.mapper=mapper;
        this.tx=tx;
        this.alerts=alerts;
        this.cipher=new VctCredentialCipher(key);
    }

    public record Config(String host,String protocol,int seconds,boolean enabled,String community,String watchMac,
                         Long customerId,MibPolicy policy) {
        public Config(String host,String protocol,int seconds,boolean enabled,String community,String watchMac) {
            this(host,protocol,seconds,enabled,community,watchMac,null,null);
        }
        @Override public String toString() { return protocol; }
    }

    void configure(long id,Config c,String actor) {
        boolean ip="IP".equals(c.protocol());
        if (ip && (c.policy()==null || c.policy().gateway().isEmpty() || !c.policy().contexts().isEmpty()
            || jdbc.queryForList("select id from nms_customers where status='ACTIVE' and id=?",c.customerId()).isEmpty()))
            throw AccessController.bad("请配置有效客户、网络域及网关接口对应的 VLAN");
        String watch=ip?"":AccessController.addresses(c.watchMac());
        if (watch.contains(",")) throw AccessController.bad("每个采集源可指定一个重点观测标识");
        if (c.host()==null || !c.host().matches("([0-9]{1,3}\\.){3}[0-9]{1,3}")
            || Arrays.stream(c.host().split("\\.")).anyMatch(part->Integer.parseInt(part)>255)
            || !(ip || "CAPWAP".equals(c.protocol()) || "FDB".equals(c.protocol())) || c.seconds()<30 || c.seconds()>86400)
            throw AccessController.bad("请填写有效的 IPv4 地址、采集协议及 30 至 86400 秒周期");
        if (ip && c.enabled() && !jdbc.queryForList(
            "select id from nms_switches where mgmt_ip=? and polling_enabled and snmp_community is not null",c.host()).isEmpty())
            throw AccessController.conflict("该地址已由交换机采集，请在交换机 MIB 能力中授权网关接口");
        if (c.enabled() && c.host().equals(Objects.toString(legacyHost,"").trim()))
            throw AccessController.conflict("该地址已由全局 AC 配置使用，请先停用原配置并重启");
        if (jdbc.queryForList("select id from access_devices where id=? and not archived for update",id).isEmpty())
            throw AccessController.bad("目标设备不可用");
        jdbc.execute("lock table access_sources in share row exclusive mode");
        if (!jdbc.queryForList("select 1 from access_sources where host=?::inet and device_id<>?",c.host(),id).isEmpty())
            throw AccessController.conflict("采集地址已被其他设备使用");
        var existing=jdbc.queryForList("select secret from access_sources where device_id=? and host=?::inet",String.class,id,c.host());
        if (!cipher.isConfigured()) throw AccessController.bad("请先配置 APP_ACCESS_CREDENTIAL_KEY");
        String secret=c.community()==null || c.community().isBlank()
            ? existing.stream().findFirst().orElseThrow(()->AccessController.bad("新地址需要填写只读团体字"))
            : cipher.encrypt(c.community());
        jdbc.update("""
            insert into access_sources(device_id,host,protocol,period_seconds,enabled,secret,watch_mac)
            values(?,?::inet,?,?,?,?,nullif(?,'')) on conflict(device_id) do update set host=excluded.host,
            protocol=excluded.protocol,period_seconds=excluded.period_seconds,enabled=excluded.enabled,
            secret=excluded.secret,watch_mac=excluded.watch_mac,revision=access_sources.revision+1,last_attempt=null,last_success=null,
            state='PENDING',samples='{}',missing='{}'
            """,id,c.host(),c.protocol(),c.seconds(),c.enabled(),secret,watch);
        jdbc.update("update access_sources set customer_id=?,mib_policy=?::jsonb,coverage=null where device_id=?",
            ip?c.customerId():null,ip?mapper.valueToTree(c.policy()).toString():null,id);
        event(id,"CONFIG",c.host(),null,c.protocol()+" "+c.enabled()+" "+watch,actor);
    }

    @Scheduled(scheduler="accessScheduler",fixedDelay=1500)
    public void requested() {
        jdbc.update("""
            update access_jobs set state='UNKNOWN',finished_at=now()
            where finished_at is null and created_at<now()-interval '10 minutes'
            """);
        var jobs=jdbc.queryForList("""
            update access_jobs set state='RUNNING' where id=(select id from access_jobs
                where state='PENDING' order by id limit 1 for update skip locked)
            returning id,device_id,revision,actor
            """);
        for (var job:jobs) {
            String result;
            try {
                result=poll((Long)job.get("device_id"),(String)job.get("actor"),(Long)job.get("revision"));
            } catch (org.springframework.web.server.ResponseStatusException changed) {
                result="CANCELLED";
            }
            jdbc.update("update access_jobs set state=?,finished_at=now() where id=? and state='RUNNING'",
                result,job.get("id"));
        }
    }

    @Scheduled(scheduler="accessScheduler",fixedDelay=10000)
    public void scheduled() {
        for (long id : jdbc.queryForList("""
            select device_id from access_sources s where enabled and
            not exists(select 1 from access_jobs j where j.device_id=s.device_id and j.finished_at is null) and
            (last_attempt is null or last_attempt<=now()-make_interval(secs=>period_seconds))
            order by last_attempt nulls first limit 8
            """,Long.class)) {
            try { poll(id,"SYSTEM"); }
            catch (org.springframework.web.server.ResponseStatusException changed) { /* concurrent edit */ }
        }
    }

    public String poll(long id,String actor) {
        return poll(id,actor,null);
    }

    private String poll(long id,String actor,Long revision) {
        if (!running.add(id)) throw AccessController.conflict("该设备正在采集");
        try {
            var rows=jdbc.queryForList("""
                select host(host) address,protocol,customer_id,mib_policy::text mib_policy,secret,revision,watch_mac,samples::text previous,missing::text missing,
                    state='READY' and last_success>=now()-make_interval(secs=>2*period_seconds) continuous
                from access_sources where device_id=? and enabled
                """,id);
            if (rows.isEmpty()) throw AccessController.bad("请先启用采集配置");
            var row=rows.get(0);
            if (revision!=null && !revision.equals(row.get("revision"))) throw AccessController.conflict("配置已变更");
            boolean wireless="CAPWAP".equals(row.get("protocol"));
            var samples=new TreeMap<String,String>();
            String state;
            Throwable cause = null;
            if (row.get("address").equals(Objects.toString(legacyHost,"").trim()))
                return persist(id,actor,row,wireless,samples,"DUPLICATE_SOURCE");
            try {
                var target=new NmsSnmpTarget(null,(String)row.get("address"),"v2c",cipher.decrypt((String)row.get("secret")));
                if ("IP".equals(row.get("protocol"))) {
                    var neighbors=snmp.neighbors(target);
                    row.put("neighbors",neighbors);
                    state=neighbors.entries().isEmpty() && neighbors.coverage().status().startsWith("SUCCESS")?
                        "NO_EVIDENCE":neighbors.coverage().coverageComplete()?"READY":neighbors.coverage().status();
                } else if (wireless) {
                    samples.putAll(snmp.stationTable(target));
                    state=samples.isEmpty()?"NO_EVIDENCE":"READY";
                } else {
                    var snapshot=snmp.collect(new NmsSnmpTarget(null,target.host(),"v2c",target.community(),false,false,Map.of()));
                    row.put("coverage",snapshot.metrics().get("coverage"));
                    boolean incomplete=Boolean.FALSE.equals(snapshot.metrics().get("fdbComplete"));
                    for (var entry:snapshot.macEntries()) {
                        if (entry.ifIndex()!=null) samples.merge(AccessController.addresses(entry.macAddress()),
                            "ifIndex "+entry.ifIndex(),(a,b)->a.equals(b)?a:"CONFLICT");
                    }
                    state=incomplete?"PARTIAL":samples.isEmpty()?"NO_EVIDENCE":"READY";
                }
            } catch (IllegalStateException invalid) {
                state="CREDENTIAL_ERROR";
                cause = invalid;
            } catch (NmsSnmpSwitchCollector.CollectionException failure) {
                state="SNMP_ERROR";
                cause = failure;
            } catch (java.io.IOException failure) {
                state="TRANSPORT_ERROR";
                cause = failure;
            } catch (RuntimeException failure) {
                state="FAILED";
                cause = failure;
            }
            if (cause != null) {
                log.warn("Access poll failed deviceId={} ip={} protocol={} state={} reason={} exception={}",
                    id, row.get("address"), row.get("protocol"), state,
                    cause instanceof NmsSnmpSwitchCollector.CollectionException ? FailureDetails.field(cause.getMessage()) : state,
                    FailureDetails.describe(cause));
            }
            return persist(id,actor,row,wireless,samples,state);
        } finally {
            running.remove(id);
        }
    }

    private String persist(long id,String actor,Map<String,Object> row,boolean wireless,
                           Map<String,String> samples,String state) {
        try {
            String json=mapper.writeValueAsString(samples);
            Map<String,String> previous=mapper.readValue((String)row.get("previous"),new TypeReference<>() {});
            boolean ready=state.equals("READY");
            boolean continuous=Boolean.TRUE.equals(row.get("continuous"));
            Map<String,String> missing=mapper.readValue((String)row.get("missing"),new TypeReference<>() {});
            Map<String,String> absent=new HashMap<>();
            if (ready && continuous) {
                absent.putAll(previous);
                absent.keySet().removeAll(samples.keySet());
            }
            String pending=mapper.writeValueAsString(absent);
            return tx.execute(status->{
                if (jdbc.update("""
                    update access_sources set state=?,missing=?::jsonb,last_attempt=now(),revision=revision+1,
                    samples=case when ? then ?::jsonb else samples end,
                    last_success=case when ? then now() else last_success end
                    where device_id=? and revision=? and enabled
                    """,state,pending,ready,json,ready,id,row.get("revision"))!=1)
                    throw AccessController.conflict("配置或采集结果已变化，请刷新");
                if (row.get("coverage")!=null)
                    jdbc.update("update access_sources set coverage=?::jsonb where device_id=?",
                        mapper.valueToTree(row.get("coverage")).toString(),id);
                if (row.get("neighbors") instanceof MibTables.Neighbors n) {
                    jdbc.update("update access_sources set coverage=?::jsonb where device_id=?",
                        mapper.valueToTree(n.coverage()).toString(),id);
                    com.smartpatch.panel.service.MibEvidence.save(jdbc,(Long)row.get("customer_id"),null,id,
                        MibPolicy.parse(row.get("mib_policy")),n.entries());
                }
                if (ready && continuous) missing.forEach((mac,old)->{
                    if (!samples.containsKey(mac)) event(id,"LEFT_SOURCE",mac,old,null,actor);
                });
                if (ready) samples.forEach((mac,value)->{
                    String old=previous.get(mac);
                    if (!value.equals(old)) {

                        String kind="CONFLICT".equals(value)?"CONFLICT":old==null||!continuous?"SEEN":
                            wireless?"ROAM":"PORT_CHANGE";
                        if (wireless && "ROAM".equals(kind) && !jdbc.queryForList("""
                            select 1 from access_sources where device_id<>? and enabled and protocol='CAPWAP'
                            and state='READY' and last_success>=now()-make_interval(secs=>2*period_seconds)
                            and jsonb_exists(samples,?)
                            """,id,mac).isEmpty()) kind="CONFLICT";
                        event(id,kind,mac,old,value,actor);
                    }
                });
                String watch=(String)row.get("watch_mac");
                if (ready && watch!=null) {
                    boolean present=samples.containsKey(watch);
                    if (present || continuous && missing.containsKey(watch)) {
                        String label=row.get("address")+" / "+watch;
                        alerts.observe("ACCESS:"+id+":"+watch,present?null:"ACCESS_MISSING",false,
                            "ACCESS_DEVICE",id,"重点终端未在指定采集源出现",
                            label+(present?" 已重新观测到":" 连续两次有效采集未出现，请核对接入位置和采集覆盖范围"),
                            Map.of("deviceId",id,"identity",watch,"host",row.get("address")));
                    }
                }
                if (!"SYSTEM".equals(actor)) event(id,"POLL",(String)row.get("address"),null,state,actor);
                return state;
            });
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("采集快照格式错误");
        }
    }

    private void event(long id,String kind,String identity,String old,String value,String actor) {
        jdbc.update("""
            insert into access_events(source_id,kind,identity,previous_value,current_value,actor,context)
            select ?,?,?,?,?,?,to_jsonb(t) from access_tree t where t.id=? limit 1
            """,id,kind,identity,old,value,actor,id);
    }
}
