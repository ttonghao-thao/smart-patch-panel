package com.smartpatch.panel.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class NmsPortRelationImportService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsCorrelationService correlationService;

    public Long importRow(Map<String, String> row) {
        String relationCode = required(row, "relation_code");
        Long customerId = customerId(value(row, "customer_code", "CUST_001"));
        Long infoPointId = infoPointId(required(row, "info_point_code"));
        Map<String, Object> panel = panel(required(row, "panel_code"));
        Long patchPanelId = ((Number) panel.get("id")).longValue();
        Long patchPanelPortId = patchPanelPortId(patchPanelId, intValue(row, "panel_port_no", true, 0));
        Long switchId = switchId(required(row, "switch_code"));
        Long switchPortId = switchPortId(switchId, required(row, "switch_if_name"));
        Long relationId = jdbcTemplate.queryForObject(
            """
            insert into nms_port_relations(
                customer_id, relation_code, info_point_id, patch_panel_id, patch_panel_port_id,
                switch_id, switch_port_id, expected_jumper_uid, port_role, mac_policy,
                mac_limit, vlan_id, relation_status, remark, updated_at
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PLANNED', ?, now())
            on conflict (relation_code) do update set
                customer_id = excluded.customer_id,
                info_point_id = excluded.info_point_id,
                patch_panel_id = excluded.patch_panel_id,
                patch_panel_port_id = excluded.patch_panel_port_id,
                switch_id = excluded.switch_id,
                switch_port_id = excluded.switch_port_id,
                expected_jumper_uid = excluded.expected_jumper_uid,
                port_role = excluded.port_role,
                mac_policy = excluded.mac_policy,
                mac_limit = excluded.mac_limit,
                vlan_id = excluded.vlan_id,
                remark = excluded.remark,
                updated_at = now()
            returning id
            """,
            Long.class,
            customerId,
            relationCode,
            infoPointId,
            patchPanelId,
            patchPanelPortId,
            switchId,
            switchPortId,
            value(row, "expected_jumper_uid", null),
            value(row, "port_role", "NORMAL_TERMINAL"),
            value(row, "mac_policy", "STRICT_SINGLE"),
            intValue(row, "mac_limit", false, 1),
            intValue(row, "vlan_id", false, null),
            value(row, "remark", null)
        );
        correlationService.evaluateRelation(relationId);
        return relationId;
    }

    private Long customerId(String customerCode) {
        try {
            return jdbcTemplate.queryForObject("select id from nms_customers where customer_code = ?", Long.class, customerCode);
        } catch (EmptyResultDataAccessException ex) {
            return jdbcTemplate.queryForObject(
                """
                insert into nms_customers(customer_code, customer_name)
                values (?, ?)
                returning id
                """,
                Long.class,
                customerCode,
                customerCode
            );
        }
    }

    private Long infoPointId(String code) {
        return lookupId("select id from info_points where code = ?", code, "信息点不存在: " + code);
    }

    private Map<String, Object> panel(String panelCode) {
        try {
            return jdbcTemplate.queryForMap("select id, panel_code from nms_patch_panels where panel_code = ?", panelCode);
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException("电子配线架不存在: " + panelCode);
        }
    }

    private Long patchPanelPortId(Long panelId, Integer portNo) {
        try {
            return jdbcTemplate.queryForObject(
                "select id from nms_patch_panel_ports where patch_panel_id = ? and port_no = ?",
                Long.class,
                panelId,
                portNo
            );
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException("配线架端口不存在: panelId=" + panelId + ", portNo=" + portNo);
        }
    }

    private Long switchId(String switchCode) {
        return lookupId("select id from nms_switches where switch_code = ?", switchCode, "交换机不存在: " + switchCode);
    }

    private Long switchPortId(Long switchId, String ifName) {
        try {
            return jdbcTemplate.queryForObject(
                "select id from nms_switch_ports where switch_id = ? and if_name = ?",
                Long.class,
                switchId,
                ifName
            );
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException("交换机端口不存在: switchId=" + switchId + ", ifName=" + ifName);
        }
    }

    private Long lookupId(String sql, String value, String errorMessage) {
        try {
            return jdbcTemplate.queryForObject(sql, Long.class, value);
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException(errorMessage);
        }
    }

    private String required(Map<String, String> row, String key) {
        String value = row.get(key);
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value.trim();
    }

    private String value(Map<String, String> row, String key, String defaultValue) {
        String value = row.get(key);
        return StringUtils.hasText(value) ? value.trim() : defaultValue;
    }

    private Integer intValue(Map<String, String> row, String key, boolean required, Integer defaultValue) {
        String value = row.get(key);
        if (!StringUtils.hasText(value)) {
            if (required) {
                throw new IllegalArgumentException(key + " is required");
            }
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(key + " must be a number");
        }
    }
}
