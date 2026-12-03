package com.smartpatch.panel.service;

import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.NmsSnmpTarget;
import com.smartpatch.panel.service.snmp.SnmpMacEntry;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import com.smartpatch.panel.rack.RackEventPublisher;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NmsSnmpPollingService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsSnmpSwitchCollector collector;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;
    private final NmsSwitchPortBindingService portBindingService;
    private final RackEventPublisher rackEvents;

    @Value("${app.nms.snmp.enabled:false}")
    private boolean enabled;

    @Transactional
    public Map<String, Object> pollSwitch(Long switchId) {
        return collectSwitch(switchId, null);
    }

    @Transactional
    public Map<String, Object> pollSwitchForMacScan(Long switchId, Long scanJobId) {
        if (scanJobId == null) {
            throw new IllegalArgumentException("scanJobId is required");
        }
        return collectSwitch(switchId, scanJobId);
    }

    private Map<String, Object> collectSwitch(Long switchId, Long scanJobId) {
        Map<String, Object> switchRow = jdbcTemplate.queryForMap("select * from nms_switches where id = ?", switchId);
        NmsSnmpSnapshot snapshot = collector.collect(target(switchRow));
        jdbcTemplate.update(
            """
            update nms_switches
            set sys_name = ?,
                sys_descr = ?,
                sys_object_id = ?,
                online_status = ?,
                last_poll_time = now(),
                updated_at = now()
            where id = ?
            """,
            snapshot.sysName(),
            snapshot.sysDescr(),
            snapshot.sysObjectId(),
            "ONLINE",
            switchId
        );
        Long customerId = number(switchRow.get("customer_id"));
        jdbcTemplate.update(
            "update nms_switch_ports set status = 'STALE', admin_status = 'UNKNOWN', oper_status = 'UNKNOWN', device_port_id = null, binding_method = null where switch_id = ?",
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
            "select id from nms_switches where polling_enabled = true",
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
                jdbcTemplate.update(
                    """
                    update nms_switches
                    set online_status = 'OFFLINE',
                        last_poll_time = now(),
                        updated_at = now()
                    where id = ?
                    """,
                    id
                );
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
            throw new IllegalStateException("Switch SNMP configuration is incomplete or unsupported");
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
            insert into nms_mac_snapshots(customer_id, switch_id, switch_port_id, mac_address, vlan_id, source, scan_job_id)
            values (?, ?, (select id from nms_switch_ports where switch_id = ? and if_index = ?), ?, ?, 'SNMP', ?)
            """,
            customerId,
            switchId,
            switchId,
            mac.ifIndex(),
            mac.macAddress(),
            mac.vlanId(),
            scanJobId
        );
        if (scanJobId != null) {
            jdbcTemplate.update(
                """
                    insert into scan_results(
                        job_id, switch_id, switch_port_id, if_index, ip_address, mac_address,
                        device_name, port_name, vlan, snmp_version, snapshot_time, source
                    ) values (
                        ?, ?, (select id from nms_switch_ports where switch_id = ? and if_index = ?), ?, ?, ?,
                        ?, (select coalesce(if_name, if_descr) from nms_switch_ports where switch_id = ? and if_index = ?),
                        ?, ?, now(), 'SNMP'
                    )
                    on conflict do nothing
                    """,
                scanJobId,
                switchId,
                switchId,
                mac.ifIndex(),
                mac.ifIndex(),
                switchRow.get("mgmt_ip"),
                mac.macAddress(),
                switchRow.get("switch_name"),
                switchId,
                mac.ifIndex(),
                mac.vlanId() == null ? null : String.valueOf(mac.vlanId()),
                switchRow.get("snmp_version")
            );
        }
        jdbcTemplate.update(
            """
            update nms_switch_ports
            set last_mac = ?,
                mac_count = (
                    select count(distinct mac_address)
                    from nms_mac_snapshots
                    where switch_port_id = nms_switch_ports.id
                      and snapshot_time > now() - interval '10 minutes'
                ),
                updated_at = now()
            where switch_id = ? and if_index = ?
            """,
            mac.macAddress(),
            switchId,
            mac.ifIndex()
        );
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
