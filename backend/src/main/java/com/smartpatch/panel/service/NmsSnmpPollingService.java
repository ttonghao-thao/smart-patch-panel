package com.smartpatch.panel.service;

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

    @Value("${app.nms.snmp.enabled:false}")
    private boolean enabled;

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
        if (jdbcTemplate.update("""
            update scan_job_targets set status = 'SUCCESS', switch_id = ?, mac_count = (
                select count(*) from scan_results where job_id = ? and switch_id = ?
            ), finished_at = now()
            where id = ? and job_id = ? and status = 'RUNNING'
            """, result.get("switchId"), scanJobId, switchId, targetId, scanJobId) != 1) {
            throw new IllegalStateException("SNMP scan target has lost its execution claim");
        }
    }

    private Map<String, Object> collectSwitch(Long switchId, Long scanJobId, String expectedIp) {
        Boolean acquired = jdbcTemplate.queryForObject(
            "select pg_try_advisory_xact_lock(hashtextextended('spp-snmp:' || cast(? as text), 0))", Boolean.class, switchId);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该交换机已有采集正在执行");
        }
        Map<String, Object> switchRow = jdbcTemplate.queryForList("""
            select sw.id, sw.mgmt_ip, sw.snmp_version, sw.snmp_community, sw.switch_name, sw.customer_id,
                   sw.rack_id, sw.polling_enabled
            from nms_switches sw left join devices device on device.id = sw.device_id
            where sw.id = ? and (device.id is null or device.status = 'ACTIVE')
            """, switchId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "交换机不存在或设备已停用"));
        NmsSnmpTarget snmpTarget = target(switchRow);
        if (expectedIp != null && (!expectedIp.equals(snmpTarget.host()) || Boolean.FALSE.equals(switchRow.get("polling_enabled")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "目标管理 IP 已变更或设备已停用，请重新预览");
        }
        NmsSnmpSnapshot snapshot;
        try {
            snapshot = collector.collect(snmpTarget);
        } catch (RuntimeException error) {
            String reason = error instanceof CollectionException failure ? failure.getMessage()
                : "交换机未返回可用的 SNMP 采集结果，请检查连通性与 SNMP 配置";
            log.warn("SNMP collection failed switchId={} ip={} version={} scanJobId={} type={} reason={}",
                switchId, snmpTarget.host(), snmpTarget.version(), scanJobId, error.getClass().getSimpleName(), reason);
            jdbcTemplate.update("""
                update nms_switches set online_status = 'OFFLINE', last_poll_time = now(), updated_at = now()
                where id = ? and (mgmt_ip, snmp_version, snmp_community) = (?, ?, ?)
                """, switchId, switchRow.get("mgmt_ip"), switchRow.get("snmp_version"), switchRow.get("snmp_community"));
            throw new CollectionFailure(reason);
        }
        int updated = jdbcTemplate.update(
            """
            update nms_switches
            set sys_name = ?,
                sys_descr = ?,
                sys_object_id = ?,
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
        int macs = 0;
        for (SnmpMacEntry mac : snapshot.macEntries()) {
            insertMacSnapshot(customerId, switchId, mac, scanJobId, switchRow);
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
            "status", "ONLINE"
        );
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

    @Transactional
    @Scheduled(fixedDelayString = "${app.nms.snmp.fixed-delay-ms:120000}")
    public void scheduledPoll() {
        if (enabled) {
            pollAllEnabled();
        }
    }

    private NmsSnmpTarget target(Map<String, Object> switchRow) {
        String version = string(switchRow.get("snmp_version"));
        String community = string(switchRow.get("snmp_community"));
        String host = string(switchRow.get("mgmt_ip"));
        if (host == null || community == null || !("v1".equalsIgnoreCase(version) || "v2c".equalsIgnoreCase(version))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请在设备管理中填写管理 IP、SNMP v1 或 v2c 及团体字后再采集");
        }
        return new NmsSnmpTarget(
            number(switchRow.get("id")),
            host,
            version.toLowerCase(),
            community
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
        Map<String, Object> switchRow
    ) {
        jdbcTemplate.update(
            """
            insert into nms_mac_snapshots(customer_id, switch_id, switch_port_id, mac_address, vlan_id, source, scan_job_id, device_port_id)
            select ?, ?, observed.id, ?, ?, 'SNMP', ?, observed.device_port_id
            from (select 1) entry left join nms_switch_ports observed
                 on observed.switch_id = ? and observed.if_index = ? and observed.status <> 'STALE'
            """,
            customerId, switchId, mac.macAddress(), mac.vlanId(), scanJobId, switchId, mac.ifIndex()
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
