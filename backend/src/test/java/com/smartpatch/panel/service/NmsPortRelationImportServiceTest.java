package com.smartpatch.panel.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsPortRelationImportServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsCorrelationService correlationService = org.mockito.Mockito.mock(NmsCorrelationService.class);
    private final NmsPortRelationImportService service = new NmsPortRelationImportService(jdbcTemplate, correlationService);

    @Test
    void importsRelationByBusinessCodesAndTriggersCorrelation() {
        when(jdbcTemplate.queryForObject("select id from nms_customers where customer_code = ?", Long.class, "CUST_001")).thenReturn(1L);
        when(jdbcTemplate.queryForObject("select id from info_points where code = ?", Long.class, "IP-001")).thenReturn(11L);
        when(jdbcTemplate.queryForMap("select id, panel_code from nms_patch_panels where panel_code = ?", "PP-001"))
            .thenReturn(Map.of("id", 21L, "panel_code", "PP-001"));
        when(jdbcTemplate.queryForObject("select id from nms_patch_panel_ports where patch_panel_id = ? and port_no = ?", Long.class, 21L, 8))
            .thenReturn(22L);
        when(jdbcTemplate.queryForObject("select id from nms_switches where switch_code = ?", Long.class, "SW-001"))
            .thenReturn(31L);
        when(jdbcTemplate.queryForObject("select id from nms_switch_ports where switch_id = ? and if_name = ?", Long.class, 31L, "GE0/0/8"))
            .thenReturn(32L);
        when(jdbcTemplate.queryForObject(startsWith("insert into nms_port_relations"), eq(Long.class), any(Object[].class)))
            .thenReturn(99L);

        Map<String, String> row = new LinkedHashMap<>();
        row.put("customer_code", "CUST_001");
        row.put("relation_code", "REL-001");
        row.put("info_point_code", "IP-001");
        row.put("panel_code", "PP-001");
        row.put("panel_port_no", "8");
        row.put("switch_code", "SW-001");
        row.put("switch_if_name", "GE0/0/8");
        row.put("expected_jumper_uid", "JUMP-001");
        row.put("port_role", "NORMAL_TERMINAL");
        row.put("mac_policy", "STRICT_SINGLE");
        row.put("mac_limit", "1");
        row.put("vlan_id", "10");
        row.put("remark", "demo");

        service.importRow(row);

        verify(jdbcTemplate).queryForObject(
            startsWith("insert into nms_port_relations"),
            eq(Long.class),
            any(Object[].class)
        );
        verify(correlationService).evaluateRelation(99L);
    }
}
