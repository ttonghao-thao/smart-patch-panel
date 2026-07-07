package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class OpsMonitorControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final OpsMonitorController controller = new OpsMonitorController(
        jdbcTemplate,
        commandDispatchService,
        new ObjectMapper()
    );

    @Test
    void snapshotUsesDtuIdAsDeviceIdentifierAndCombinesLatestMetrics() {
        Timestamp now = Timestamp.from(Instant.parse("2026-07-07T08:00:00Z"));
        Map<String, Object> dtu = new LinkedHashMap<>();
        dtu.put("id", 9L);
        dtu.put("code", "DTU_001");
        dtu.put("name", "核心 DTU");
        dtu.put("customer_id", "CUST_001");
        dtu.put("firmware_version", "v2.1.3");
        dtu.put("hardware_version", "Rev A3");
        dtu.put("network_type", "wifi");
        dtu.put("signal_strength", -45);
        dtu.put("online_status", "ONLINE");
        dtu.put("heartbeat_time", now);
        dtu.put("panel_count", 12);
        dtu.put("panel_online", 10);
        dtu.put("panel_offline", 2);
        dtu.put("rs485_status", "normal");
        dtu.put("uptime_ms", 280000L);
        when(jdbcTemplate.queryForMap(contains("from dtu_controllers"), eq(9L))).thenReturn(dtu);
        when(jdbcTemplate.queryForList(contains("from dtu_status_metric_readings"), eq(9L), eq(1))).thenReturn(List.of(Map.of(
            "cpu_usage", 35.5,
            "memory_usage", 42.0,
            "hardware_temperature", 45.5,
            "sample_time", now
        )));
        when(jdbcTemplate.queryForList(contains("from dtu_env_readings"), eq(9L), eq(1))).thenReturn(List.of(Map.of(
            "environment_temperature", 28.5,
            "humidity", 65.2,
            "sample_time", now
        )));

        Map<String, Object> snapshot = controller.snapshot(9L);

        Map<?, ?> device = (Map<?, ?>) snapshot.get("device");
        Map<?, ?> latest = (Map<?, ?>) snapshot.get("latest");
        assertThat(device.get("deviceId")).isEqualTo("DTU_001");
        assertThat(device.containsKey("sn")).isFalse();
        assertThat(latest.get("cpuUsage")).isEqualTo(35.5);
        assertThat(latest.get("environmentTemperature")).isEqualTo(28.5);
    }

    @Test
    void refreshDispatchesDtuStatusAndEnvironmentQueries() {
        when(commandDispatchService.dispatchDtuCommand(eq(9L), eq("QUERY_DTU_STATUS"), eq("dtu"), any(), eq("operator")))
            .thenReturn(Map.of("commandNo", "CMD-STATUS"));
        when(commandDispatchService.dispatchDtuCommand(eq(9L), eq("QUERY_ENV_SENSOR"), eq("all"), any(), eq("operator")))
            .thenReturn(Map.of("commandNo", "CMD-ENV"));

        Map<String, Object> result = controller.refresh(9L);

        verify(commandDispatchService).dispatchDtuCommand(eq(9L), eq("QUERY_DTU_STATUS"), eq("dtu"), any(), eq("operator"));
        verify(commandDispatchService).dispatchDtuCommand(eq(9L), eq("QUERY_ENV_SENSOR"), eq("all"), any(), eq("operator"));
        assertThat(result.get("statusCommand")).isEqualTo(Map.of("commandNo", "CMD-STATUS"));
        assertThat(result.get("envCommand")).isEqualTo(Map.of("commandNo", "CMD-ENV"));
    }
}
