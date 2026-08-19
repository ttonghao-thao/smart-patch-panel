package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsMacMonitoringServiceTest {

    @Test
    void savesPolicyAgainstConfiguredPortWhenSwitchIsOffline() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        NmsServiceHealthService healthService = mock(NmsServiceHealthService.class);
        NmsOperationAuditService auditService = mock(NmsOperationAuditService.class);
        when(jdbcTemplate.queryForList(anyString(), eq(101L))).thenReturn(List.of(Map.of(
            "device_port_id", 101L
        )));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(0, 1);
        Map<String, Object> saved = Map.of(
            "id", 9L, "device_port_id", 101L, "port_name", "GE1", "status", "ACTIVE"
        );
        when(jdbcTemplate.queryForMap(anyString(), eq(101L))).thenReturn(saved);
        NmsMacMonitoringService service = new NmsMacMonitoringService(jdbcTemplate, healthService, auditService);

        Map<String, Object> result = service.upsertPolicy(Map.of("devicePortId", 101L), "operator-a");

        assertTrue(result.equals(saved));
        verify(jdbcTemplate).update(
            org.mockito.ArgumentMatchers.contains("insert into nms_mac_policies"),
            eq(101L), org.mockito.ArgumentMatchers.isNull(), eq("端口 MAC 监控策略"),
            eq("NORMAL_TERMINAL"), eq("STRICT_SINGLE"), eq(1), eq(180), eq(300), eq(5)
        );
        verify(auditService).log(
            "operator-a", "MAC_POLICY_UPSERT", "DEVICE_PORT", 101L,
            saved, "SUCCESS", "MAC 监控策略已保存"
        );
    }

    @Test
    void analyzeRecentSnapshotsWritesColumnsThatExistInMigration() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        NmsServiceHealthService healthService = mock(NmsServiceHealthService.class);
        NmsOperationAuditService auditService = mock(NmsOperationAuditService.class);
        List<String> updateSql = new ArrayList<>();
        doAnswer(invocation -> {
            updateSql.add(invocation.getArgument(0));
            return 0;
        }).when(jdbcTemplate).update(anyString());
        doAnswer(invocation -> {
            updateSql.add(invocation.getArgument(0));
            return 1;
        }).when(jdbcTemplate).update(anyString(), any(Object[].class));
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class))).thenReturn(12L);

        NmsMacMonitoringService service = new NmsMacMonitoringService(jdbcTemplate, healthService, auditService);
        service.analyzeRecentSnapshots();

        String analysisInsert = updateSql.stream()
            .filter(sql -> sql.contains("insert into nms_mac_analysis_runs"))
            .findFirst()
            .orElseThrow();
        assertTrue(analysisInsert.contains("snapshots_scanned"));
        assertTrue(analysisInsert.contains("events_created"));
        assertTrue(analysisInsert.contains("alerts_created"));
        assertTrue(updateSql.stream().anyMatch(sql -> sql.contains("planned_port_links") && sql.contains("info_point_profiles")));
        assertTrue(updateSql.stream().anyMatch(sql -> sql.contains("MAC_MOVED")));
        assertTrue(updateSql.stream().anyMatch(sql -> sql.contains("MAC_FLAPPING")));
        assertTrue(updateSql.stream().anyMatch(sql -> sql.contains("status = 'RECOVERED'")));
        assertFalse(analysisInsert.contains("duration_ms"));
        assertFalse(analysisInsert.contains("snapshot_count"));
        assertFalse(analysisInsert.contains("event_count"));
        assertFalse(analysisInsert.contains("result_json"));
        verify(healthService).markSuccess(eq("MAC_ANALYZER"), eq("MAC 监控"), any());
    }
}
