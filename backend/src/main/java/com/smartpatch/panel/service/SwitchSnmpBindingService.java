package com.smartpatch.panel.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the NMS SNMP target explicitly bound to the unified switch asset. */
@Service
@RequiredArgsConstructor
public class SwitchSnmpBindingService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public Long syncDevice(Long deviceId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select id, device_id, model, vendor, ip_address, snmp_version, snmp_community,
                       rack_id, start_u
                from devices
                where id = ? and status = 'ACTIVE' and upper(device_type) = 'SWITCH'
                for update
                """,
            deviceId
        );
        Map<String, Object> device = rows.isEmpty() ? Map.of() : rows.get(0);
        String ipAddress = text(device.get("ip_address"));
        String snmpVersion = text(device.get("snmp_version"));
        String snmpCommunity = text(device.get("snmp_community"));
        if (ipAddress == null || snmpCommunity == null || !isSupportedVersion(snmpVersion)) {
            jdbcTemplate.update(
                """
                    update nms_switches
                    set snmp_community = null, online_status = 'UNKNOWN', collection_status = 'UNKNOWN',
                        last_successful_poll_at = null, last_poll_diagnostic = null, updated_at = now()
                    where device_id = ? and snmp_community is not null
                    """,
                deviceId
            );
            return null;
        }
        String deviceCode = String.valueOf(device.get("device_id"));
        return jdbcTemplate.queryForObject(
            """
                insert into nms_switches(
                    device_id, switch_code, switch_name, mgmt_ip, vendor, model,
                    snmp_version, snmp_community, rack_id, u_position, polling_enabled, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, now())
                on conflict (switch_code) do update set
                    device_id = excluded.device_id,
                    switch_name = excluded.switch_name,
                    inventory_at = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then null else nms_switches.inventory_at end,
                    discovery_at = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then null else nms_switches.discovery_at end,
                    online_status = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then 'UNKNOWN' else nms_switches.online_status end,
                    last_successful_poll_at = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then null else nms_switches.last_successful_poll_at end,
                    collection_status = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then 'UNKNOWN' else nms_switches.collection_status end,
                    last_poll_diagnostic = case when (nms_switches.mgmt_ip, nms_switches.snmp_version, nms_switches.snmp_community)
                        is distinct from (excluded.mgmt_ip, excluded.snmp_version, excluded.snmp_community)
                        then null else nms_switches.last_poll_diagnostic end,
                    mgmt_ip = excluded.mgmt_ip,
                    vendor = excluded.vendor,
                    model = excluded.model,
                    snmp_version = excluded.snmp_version,
                    snmp_community = excluded.snmp_community,
                    rack_id = excluded.rack_id,
                    u_position = excluded.u_position,
                    updated_at = now()
                returning id
                """,
            Long.class,
            deviceId,
            deviceCode,
            deviceCode,
            ipAddress,
            device.get("vendor"),
            device.get("model"),
            snmpVersion.toLowerCase(Locale.ROOT),
            snmpCommunity,
            device.get("rack_id"),
            device.get("start_u")
        );
    }

    private boolean isSupportedVersion(String value) {
        return "v1".equalsIgnoreCase(value) || "v2c".equalsIgnoreCase(value);
    }

    private String text(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }
}
