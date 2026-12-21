package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector.CollectionException;
import com.smartpatch.panel.service.snmp.NmsSnmpTarget;
import com.smartpatch.panel.service.snmp.SnmpMacEntry;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import com.smartpatch.panel.rack.RackEventPublisher;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class NmsSnmpPollingService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsSnmpSwitchCollector collector;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;
    private final NmsSwitchPortBindingService portBindingService;
    private final RackEventPublisher rackEvents;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher events;

    @Value("${app.nms.snmp.offline-threshold:3}")
    private int offlineThreshold = 3;

    @Transactional(noRollbackFor = CollectionFailure.class)
    public Map<String, Object> pollSwitch(Long switchId) {
        return collectSwitch(switchId, null, null);
    }

    @Transactional(noRollbackFor = CollectionFailure.class)
    public Map<String, Object> pollSwitchForMacScan(Long switchId, Long scanJobId) {
        if (scanJobId == null) {
            throw new IllegalArgumentException("scanJobId is required");
        }
        return collectSwitch(switchId, scanJobId, null);
    }

    @Transactional(noRollbackFor = CollectionFailure.class)
    public void pollScanTarget(Long switchId, Long scanJobId, Long targetId, String expectedIp) {
        Map<String, Object> result = collectSwitch(switchId, scanJobId, expectedIp);
        boolean incomplete=Boolean.FALSE.equals(result.get("fdbComplete"));
        if (jdbcTemplate.update("""
            update scan_job_targets set status = ?,error_code=?,error_message=?,switch_id = ?, mac_count = (
                select count(*) from scan_results where job_id = ? and switch_id = ?
            ), finished_at = now()
            where id = ? and job_id = ? and status = 'RUNNING'
            """, incomplete?"UNKNOWN":"SUCCESS",incomplete?"FDB_PARTIAL":null,incomplete?result.get("diagnostic"):null,
                result.get("switchId"), scanJobId, switchId, targetId, scanJobId) != 1) {
            throw new IllegalStateException("SNMP scan target has lost its execution claim");
        }
    }

    @Transactional(noRollbackFor = CollectionFailure.class)
    public void pollIfDue(Long switchId,long intervalMs,int extraSeconds) {
        // Another worker or a manual scan may have refreshed the switch while this job was queued.
        if (!tryLock(switchId)) return;
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select 1 from nms_switches where id=? and polling_enabled and (
                 last_poll_time is null or last_poll_time<=now()-coalesce(poll_seconds*1000,?)*interval '1 millisecond'
                 or recheck_at<=now() and last_poll_time<=now()-?*interval '1 second'))
            """,Boolean.class,switchId,intervalMs,extraSeconds))) collectLocked(switchId,null,null);
    }

    @Transactional
    public void checkTrapPort(long switchId) {
        if (!tryLock(switchId)) return;
        var rows = jdbcTemplate.queryForList("""
            select sw.id,sw.mgmt_ip,sw.snmp_version,sw.snmp_community,t.if_index
            from switch_traps t join nms_switches sw on sw.id=t.switch_id join devices d on d.id=sw.device_id
            where sw.id=? and sw.polling_enabled and d.status='ACTIVE' and d.ip_address=sw.mgmt_ip
              and d.device_type='SWITCH' and lower(d.snmp_version)=t.version
              and sw.mgmt_ip=t.source_ip and lower(sw.snmp_version)=t.version and sw.snmp_community=d.snmp_community
              and t.port_check is null and t.if_index>0 and t.event_type in ('LINK_DOWN','LINK_UP')
              and t.received_at between now()-interval '5 minutes' and now()
            order by t.received_at limit 1
            """,switchId);
        if (rows.isEmpty()) return;
        var row = rows.get(0);
        int index = (Integer) row.get("if_index");
        NmsSnmpSwitchCollector.PortCheck result = collector.checkPort(target(row),index);
        if ("UNKNOWN".equals(result.status()) || "FAILED".equals(result.status())) {
            log.warn("Trap port check switchId={} ip={} ifIndex={} status={} reason={}", switchId,
                FailureDetails.field(row.get("mgmt_ip")), index, result.status(), FailureDetails.field(result.diagnostic()));
        }
        // A GET confirms only this interface. Never refresh the FDB or device freshness clock.
        jdbcTemplate.update("""
            update switch_traps set port_check=?,port_check_diagnostic=?,checked_at=clock_timestamp()
            where switch_id=? and if_index=? and port_check is null and event_type in ('LINK_DOWN','LINK_UP')
              and source_ip=? and received_at between now()-interval '5 minutes' and now()
            """,result.status(),result.diagnostic(),switchId,index,row.get("mgmt_ip"));
    }

    private boolean tryLock(Long switchId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select pg_try_advisory_xact_lock(hashtextextended('spp-snmp:' || cast(? as text), 0))", Boolean.class, switchId));
    }

    private Map<String, Object> collectSwitch(Long switchId, Long scanJobId, String expectedIp) {
        if (!tryLock(switchId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该交换机已有采集正在执行");
        return collectLocked(switchId,scanJobId,expectedIp);
    }

    private Map<String, Object> collectLocked(Long switchId, Long scanJobId, String expectedIp) {
        Map<String, Object> switchRow = jdbcTemplate.queryForList("""
            select sw.id, sw.mgmt_ip, sw.snmp_version, sw.snmp_community, sw.switch_name, sw.customer_id,
                   sw.rack_id, sw.polling_enabled,sw.mib_profile_id,sw.sys_object_id,
                   (select metrics->>'ticks' from switch_metrics where switch_id=sw.id and sampled_at=sw.last_successful_poll_at limit 1) prior_ticks,
                   coalesce(sw.mib_policy,profile.capability_json->'standardMib')::text mib_policy,
                   profile.capability_json->'healthColumns'->>'cpu' as cpu_oid,
                   profile.capability_json->'healthColumns'->>'memory' as memory_oid,
                   profile.capability_json->'healthColumns'->>'temperature' as temperature_oid,
                   (inventory_at is null or inventory_at < now()-interval '1 day') as inventory,
                   (discovery_at is null or discovery_at < now()-interval '1 hour') as discovery
            from nms_switches sw left join devices device on device.id = sw.device_id
            left join nms_mib_profiles profile on profile.id=sw.mib_profile_id and profile.status='ACTIVE'
            where sw.id = ? and (device.id is null or device.status = 'ACTIVE')
            """, switchId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "交换机不存在或设备已停用"));
        NmsSnmpTarget snmpTarget;
        try { snmpTarget=target(switchRow); }
        catch (CollectionException invalid) { throw new CollectionFailure(invalid.getMessage()); }
        if (expectedIp != null && (!expectedIp.equals(snmpTarget.host()) || Boolean.FALSE.equals(switchRow.get("polling_enabled")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "目标管理 IP 已变更或设备已停用，请重新预览");
        }
        NmsSnmpSnapshot snapshot;
        try {
            snapshot = collector.collect(snmpTarget);
            if (Boolean.FALSE.equals(snapshot.metrics().get("complete")))
                throw new CollectionException("交换机已响应，接口状态列不完整，保留最近有效快照");
        } catch (RuntimeException error) {
            String reason = error instanceof CollectionException failure ? failure.getMessage()
                : "交换机未返回可用的 SNMP 采集结果，请检查连通性与 SNMP 配置";
            log.warn("SNMP collection failed switchId={} ip={} version={} scanJobId={} exception={} reason={}",
                switchId, snmpTarget.host(), snmpTarget.version(), scanJobId, FailureDetails.describe(error), reason);
            boolean timeout = reason.startsWith("SNMP 读取 sysName 未收到响应");
            boolean partial = reason.startsWith("交换机已响应") || reason.contains("表 OID");
            jdbcTemplate.update("""
                update nms_switches set online_status = case when ? and reach_failures+1>=? then 'OFFLINE'
                    when ? then 'ONLINE' else online_status end,
                    reach_failures=case when ? then reach_failures+1 when ? then 0 else reach_failures end,
                    collection_status=?, last_poll_diagnostic=?, last_poll_time = now(), updated_at = now()
                where id = ? and (mgmt_ip, snmp_version, snmp_community) = (?, ?, ?)
                """, timeout,Math.max(1,offlineThreshold),partial,timeout,partial,partial?"PARTIAL":"FAILED",
                reason, switchId, switchRow.get("mgmt_ip"), switchRow.get("snmp_version"), switchRow.get("snmp_community"));
            throw new CollectionFailure(reason);
        }
        int updated = jdbcTemplate.update(
            """
            update nms_switches
            set sys_name = ?,
                sys_descr = coalesce(?,sys_descr),
                sys_object_id = coalesce(?,sys_object_id),
                online_status = ?,
                last_poll_time = now(),
                last_successful_poll_at = now(),
                updated_at = now()
            where id = ? and (mgmt_ip, snmp_version, snmp_community) = (?, ?, ?)
            """,
            snapshot.sysName(),
            snapshot.sysDescr(),
            snapshot.sysObjectId(),
            "ONLINE",
            switchId,
            switchRow.get("mgmt_ip"),
            switchRow.get("snmp_version"),
            switchRow.get("snmp_community")
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "交换机 SNMP 配置已变更，请刷新后重新采集");
        }
        boolean incompleteFdb=Boolean.FALSE.equals(snapshot.metrics().get("fdbComplete"));
        boolean partial = incompleteFdb || snapshot.metrics().containsKey("partial");
        String partialReason = incompleteFdb
            ? snapshot.metrics().getOrDefault("fdbDiagnostic","FDB 状态或采集范围不完整") + "，请检查 Bridge Port、VLAN 上下文和访问视图"
            : string(snapshot.metrics().get("partialReason"));
        String diagnostic = partial ? (partialReason == null ? "接口及 MAC 已采集，附加指标不完整" : partialReason) : null;
        if (partial) {
            log.warn("SNMP collection partial switchId={} ip={} scanJobId={} reason={}",
                switchId, snmpTarget.host(), scanJobId, FailureDetails.field(diagnostic));
        }
        jdbcTemplate.update("""
            update nms_switches set reach_failures=0,collection_status=?,last_poll_diagnostic=?,
              inventory_at=case when ? then now() else inventory_at end,
              discovery_at=case when ? then now() else discovery_at end where id=?
            """,partial?"PARTIAL":"COMPLETE",diagnostic,
            snmpTarget.inventory() && snapshot.sysDescr()!=null,
            snmpTarget.discovery() && !partial,switchId);
        try {
            var metrics=new java.util.LinkedHashMap<>(snapshot.metrics());
            metrics.put("profileId",switchRow.get("mib_profile_id"));
            if (metrics.get("ticks") instanceof Number ticks && switchRow.get("prior_ticks") instanceof String prior
                && prior.matches("[0-9]{1,10}") && ticks.longValue()<Long.parseLong(prior)) {
                metrics.put("agentTimeReset",true);
                jdbcTemplate.update("update nms_switches set inventory_at=null,discovery_at=null where id=?",switchId);
            }
            if (snapshot.sysObjectId()!=null && switchRow.get("sys_object_id")!=null
                && !snapshot.sysObjectId().equals(switchRow.get("sys_object_id"))) metrics.put("agentChanged",true);
            jdbcTemplate.update("insert into switch_metrics(switch_id,metrics) values (?,?::jsonb)", switchId,
                new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(metrics));
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("指标序列化失败",failure);
        }
        // A new Trap received during a walk must still produce a subsequent check.
        jdbcTemplate.update("""
            update nms_switches set recheck_at=case
               when exists(select 1 from switch_traps where switch_id=? and state='PENDING' and last_seen_at>now())
               then greatest(recheck_at,clock_timestamp()) else null end
            where id=? and recheck_at<=now()
            """,switchId,switchId);
        if (!partial)
            jdbcTemplate.update("update switch_traps set state='REVIEWED' where switch_id=? and state='PENDING' and last_seen_at<=now()",switchId);
        if (events!=null) events.publishEvent(new SwitchPollScheduler.Sample(switchId));
        Long customerId = number(switchRow.get("customer_id"));
        jdbcTemplate.update(
            "update nms_switch_ports set status = 'STALE', mac_count = 0, last_mac = null, admin_status = 'UNKNOWN', oper_status = 'UNKNOWN', device_port_id = null, binding_method = null where switch_id = ?",
            switchId
        );
        int ports = 0;
        for (SnmpPortSnapshot port : snapshot.ports()) {
            upsertPort(customerId, switchId, port);
            ports++;
        }
        int boundPorts = portBindingService.rebuildBindings(switchId);
        recordPortChanges(switchId);
        recordSamples(switchId);
        MibEvidence.save(jdbcTemplate,customerId,switchId,null,snmpTarget.policy(),snapshot.neighbors());
        int macs = 0;
        for (SnmpMacEntry mac : snapshot.macEntries()) {
            insertMacSnapshot(customerId, switchId, mac, scanJobId, switchRow, snmpTarget.policy().scope(),
                snapshot.forwarding().isEmpty()?null:snapshot.forwarding().get(macs));
            macs++;
        }
        jdbcTemplate.update("""
            update nms_switch_ports p
            set mac_count = stats.count, last_mac = stats.last_mac
            from (
                select switch_port_id, count(distinct mac_address) as count, max(mac_address) as last_mac
                from nms_mac_snapshots where switch_id = ? and snapshot_time = now()
                group by switch_port_id
            ) stats
            where p.id = stats.switch_port_id and p.status <> 'STALE'
            """, switchId);
        if (switchRow.get("rack_id") instanceof Number rackId) {
            rackEvents.publishAfterCommit(rackId.longValue(), "SWITCH_DIAGNOSTICS_CHANGED", Map.of("switchId", switchId));
        }
        return Map.of(
            "switchId", switchId,
            "interfaces", ports,
            "ports", ports,
            "boundPorts", boundPorts,
            "macs", macs,
            "fdbComplete", !incompleteFdb,
            "collectionStatus", partial ? "PARTIAL" : "COMPLETE",
            "diagnostic", diagnostic == null ? "" : diagnostic,
            "status", "ONLINE"
        );
    }

    private void recordSamples(Long switchId) {
        jdbcTemplate.update("""
            with samples as (
                select p.id,p.device_port_id,p.oper_status,p.admin_status,p.if_index::text as idx,
                    coalesce(nullif((m.metrics->'highSpeed'->>p.if_index::text)::bigint,0),p.speed_mbps) as speed,
                    m.metrics as cur,previous.metrics as prev,extract(epoch from now()-previous.sampled_at) as seconds
                from nms_switch_ports p join switch_metrics m on m.switch_id=p.switch_id and m.sampled_at=now()
                left join lateral (select * from switch_metrics where switch_id=m.switch_id and sampled_at<now()
                    order by sampled_at desc limit 1) previous on true
                where p.switch_id=? and p.last_poll_time=now() and p.status<>'STALE'
            ), deltas as (
                select *,greatest(switch_delta(prev,cur,'hcIn',idx),switch_delta(prev,cur,'hcOut',idx)) as hc,
                    greatest(switch_delta(prev,cur,'inOctets',idx),switch_delta(prev,cur,'outOctets',idx)) as octets,
                    greatest(switch_delta(prev,cur,'crc',idx),switch_delta(prev,cur,'inErrors',idx),
                        switch_delta(prev,cur,'outErrors',idx)) as errors from samples
            )
            insert into switch_port_samples(switch_port_id,device_port_id,admin_status,oper_status,speed_mbps,utilization,errors_per_sec,crc_delta)
            select id,device_port_id,admin_status,oper_status,speed,
                800*coalesce(hc,case when speed*seconds*125000<4294967296 then octets end)/nullif(speed*seconds*1000000,0),
                errors/nullif(seconds,0),switch_delta(prev,cur,'crc',idx) from deltas
            """,switchId);
    }

    private void recordPortChanges(Long switchId) {
        jdbcTemplate.update(
            """
            insert into switch_port_state_changes as history(device_port_id, admin_status, oper_status, observed_at)
            select device_port_id, admin_status, oper_status, last_poll_time from nms_switch_ports
            where switch_id = ? and device_port_id is not null and status <> 'STALE'
              and admin_status in ('UP','DOWN') and oper_status in ('UP','DOWN')
            on conflict (device_port_id) do update set
                previous_admin_status = history.admin_status, previous_oper_status = history.oper_status,
                admin_status = excluded.admin_status, oper_status = excluded.oper_status,
                changed_at = excluded.observed_at, observed_at = excluded.observed_at
            where (history.admin_status, history.oper_status) <> (excluded.admin_status, excluded.oper_status)
              and excluded.observed_at >= history.observed_at
            """, switchId);
    }

    @Transactional
    public Map<String, Object> pollAllEnabled() {
        long started = System.currentTimeMillis();
        List<Long> ids = jdbcTemplate.queryForList(
            """
            select id from nms_switches
            where polling_enabled = true
              and nullif(btrim(mgmt_ip), '') is not null
              and lower(btrim(snmp_version)) in ('v1', 'v2c')
              and nullif(btrim(snmp_community), '') is not null
            """,
            Long.class
        );
        int success = 0;
        int failure = 0;
        for (Long id : ids) {
            try {
                pollSwitch(id);
                success++;
            } catch (RuntimeException ex) {
                failure++;
                healthService.markFailure("SNMP_WORKER", "SNMP Worker", ex, Map.of("switchId", id));
            }
        }
        Map<String, Object> result = Map.of("total", ids.size(), "success", success, "failure", failure);
        if (failure == 0) {
            healthService.markSuccess("SNMP_WORKER", "SNMP Worker", result);
        } else {
            healthService.markFailure("SNMP_WORKER", "SNMP Worker", new IllegalStateException("SNMP poll failures: " + failure), result);
        }
        recordSchedulerRun("SNMP_POLL_ALL", failure == 0 ? "SUCCESS" : "PARTIAL_FAILED", started, result, failure == 0 ? null : "failure=" + failure);
        auditService.log("system", "SNMP_POLL_ALL", "NMS", null, result, failure == 0 ? "SUCCESS" : "PARTIAL_FAILED", "SNMP 采集完成");
        return result;
    }

    private NmsSnmpTarget target(Map<String, Object> switchRow) {
        String version = string(switchRow.get("snmp_version"));
        String community = string(switchRow.get("snmp_community"));
        String host = string(switchRow.get("mgmt_ip"));
        if (host == null || community == null || !("v1".equalsIgnoreCase(version) || "v2c".equalsIgnoreCase(version))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请在设备管理中填写管理 IP、SNMP v1 或 v2c 及团体字后再采集");
        }
        Map<String,String> health = new java.util.LinkedHashMap<>();
        for (String key : List.of("cpu","memory","temperature")) {
            String column=string(switchRow.get(key+"_oid"));
            if (column!=null && column.length()<=160 && column.matches("1[.]3[.]6[.]1[.]4[.]1([.][0-9]{1,9}){3,32}"))
                health.put(key,column);
        }
        return new NmsSnmpTarget(
            number(switchRow.get("id")),
            host,
            version.toLowerCase(),
            community, Boolean.TRUE.equals(switchRow.get("inventory")), Boolean.TRUE.equals(switchRow.get("discovery")),health,
            com.smartpatch.panel.service.snmp.MibPolicy.parse(switchRow.get("mib_policy"))
        );
    }

    private void upsertPort(Long customerId, Long switchId, SnmpPortSnapshot port) {
        jdbcTemplate.update(
            """
            insert into nms_switch_ports(
                customer_id, switch_id, if_index, if_name, if_descr, admin_status, oper_status,
                speed_mbps, status, if_type, physical_interface, medium_type,
                device_port_id, binding_method, last_poll_time, updated_at
            )
            values (
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'UNKNOWN', null, null, now(), now()
            )
            on conflict (switch_id, if_index) do update set
                customer_id = coalesce(excluded.customer_id, nms_switch_ports.customer_id),
                if_name = excluded.if_name,
                if_descr = excluded.if_descr,
                admin_status = excluded.admin_status,
                oper_status = excluded.oper_status,
                speed_mbps = excluded.speed_mbps,
                status = excluded.status,
                if_type = excluded.if_type,
                physical_interface = excluded.physical_interface,
                medium_type = 'UNKNOWN',
                device_port_id = null,
                binding_method = null,
                last_poll_time = now(),
                updated_at = now()
            """,
            customerId,
            switchId,
            port.ifIndex(),
            port.ifName(),
            port.ifDescr(),
            port.adminStatus(),
            port.operStatus(),
            port.speedMbps(),
            "UP".equals(port.operStatus()) ? "ACTIVE" : "DOWN",
            port.ifType(),
            NmsSwitchPortBindingService.isPhysicalInterface(port.ifType(), port.ifName(), port.ifDescr())
        );
    }

    private void insertMacSnapshot(
        Long customerId,
        Long switchId,
        SnmpMacEntry mac,
        Long scanJobId,
        Map<String, Object> switchRow, String scope, com.smartpatch.panel.service.snmp.MibTables.Forwarding evidence
    ) {
        jdbcTemplate.update(
            """
            insert into nms_mac_snapshots(customer_id, switch_id, switch_port_id, mac_address, vlan_id, source, scan_job_id, device_port_id,
                network_scope,bridge_port,fdb_id,fdb_status,vlan_candidates,mib_context)
            select ?, ?, observed.id, ?, ?, 'SNMP', ?, observed.device_port_id, ?,?,?,?,?::integer[],?
            from (select 1) entry left join nms_switch_ports observed
                 on observed.switch_id = ? and observed.if_index = ? and observed.status <> 'STALE'
            """,
            customerId, switchId, mac.macAddress(), mac.vlanId(), scanJobId, scope,
            evidence==null?null:evidence.bridgePort(),evidence==null?null:evidence.fdbId(),evidence==null?null:evidence.status(),
            evidence==null?null:evidence.candidates().toString().replace('[','{').replace(']','}'),
            evidence==null?null:evidence.context(),switchId, mac.ifIndex()
        );
        if (scanJobId != null) {
            jdbcTemplate.update(
                """
                insert into scan_results(
                    job_id, switch_id, switch_port_id, if_index, ip_address, mac_address,
                    device_name, port_name, vlan, snmp_version, snapshot_time, source, device_port_id
                )
                select ?, ?, observed.id, ?, ?, ?, ?, coalesce(observed.if_name, observed.if_descr),
                       ?, ?, now(), 'SNMP', observed.device_port_id
                from (select 1) entry left join nms_switch_ports observed
                     on observed.switch_id = ? and observed.if_index = ? and observed.status <> 'STALE'
                on conflict do nothing
                """,
                scanJobId, switchId, mac.ifIndex(), switchRow.get("mgmt_ip"), mac.macAddress(), switchRow.get("switch_name"),
                mac.vlanId() == null ? null : String.valueOf(mac.vlanId()), switchRow.get("snmp_version"), switchId, mac.ifIndex()
            );
        }
    }

    public static final class CollectionFailure extends ResponseStatusException {
        public CollectionFailure(String reason) {
            super(HttpStatus.BAD_GATEWAY, reason);
        }
    }

    private void recordSchedulerRun(String jobName, String status, long started, Map<String, Object> result, String errorMessage) {
        jdbcTemplate.update(
            """
            insert into nms_scheduler_runs(job_name, status, started_at, finished_at, duration_ms, result_json, error_message)
            values (?, ?, to_timestamp(? / 1000.0), now(), ?, ?::jsonb, ?)
            """,
            jobName,
            status,
            started,
            System.currentTimeMillis() - started,
            "{\"total\":" + result.get("total") + ",\"success\":" + result.get("success") + ",\"failure\":" + result.get("failure") + "}",
            errorMessage
        );
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private String string(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }
}
