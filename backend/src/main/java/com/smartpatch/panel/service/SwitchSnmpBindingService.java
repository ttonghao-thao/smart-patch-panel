package com.smartpatch.panel.service;

import java.util.List;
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
                """,
            deviceId
        );
        if (rows.size() != 1) {
            return null;
        }
        Map<String, Object> device = rows.get(0);
        String ipAddress = text(device.get("ip_address"));
        String snmpVersion = text(device.get("snmp_version"));
        String snmpCommunity = text(device.get("snmp_community"));
        if (ipAddress == null || snmpCommunity == null || !isSupportedVersion(snmpVersion)) {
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
            snmpVersion.toLowerCase(),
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
