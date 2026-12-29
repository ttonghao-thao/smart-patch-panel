package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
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
import org.mockito.ArgumentCaptor;

class OpsMonitorControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final OpsMonitorController controller = new OpsMonitorController(
        jdbcTemplate,
        commandDispatchService,
        new ObjectMapper()
    );

    @Test
    void monitorListReadsVisibleControllersWithoutOtaHistory() {
        var rows = List.of(Map.<String, Object>of("id", 9L, "code", "DTU_001"));
        when(jdbcTemplate.queryForList(any(String.class))).thenReturn(rows);
        assertThat(controller.monitorDtus()).containsEntry("records", rows);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture());
        assertThat(sql.getValue()).contains("customer_id", "online_status", "archived = false and not monitor_hidden",
            "order by coalesce(heartbeat_time, last_register_at, updated_at, created_at) desc, id desc")
            .doesNotContain("mqtt_messages", "commands");
    }

    @Test
    void dtuListUsesSharedIdentityAndIncludesLatestOtaStatus() {
        when(jdbcTemplate.queryForList(any(String.class))).thenReturn(List.of(Map.of(
            "id", 9L,
            "code", "DTU_001",
            "customer_id", "CUST_001",
            "ota_status", "DOWNLOADING",
            "ota_progress", "40"
        )));

        Map<String, Object> result = controller.dtus();

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sqlCaptor.capture());
        assertThat(sqlCaptor.getValue()).contains("from dtu_controllers d")
            .contains("record_source")
            .contains("discovery_request_id")
            .contains("from commands c")
            .contains("c.command_type = 'OTA_UPGRADE'")
            .contains("ota_command.published_at")
            .contains("ota_command.mqtt_msg_id")
            .contains("ota_command.target_firmware_version")
            .contains("mm.customer_id = d.customer_id")
            .contains("mm.dtu_code = d.code")
            .contains("OTA_UPGRADE");
        assertThat(result.get("records")).isEqualTo(List.of(Map.of(
            "id", 9L,
            "code", "DTU_001",
            "customer_id", "CUST_001",
            "ota_status", "DOWNLOADING",
            "ota_progress", "40"
        )));
    }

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
        when(commandDispatchService.dispatchDtuCommand(eq(9L), eq("QUERY_DTU_STATUS"), eq("dtu"), any(), eq("operator-one")))
            .thenReturn(Map.of("commandNo", "CMD-STATUS"));
        when(commandDispatchService.dispatchDtuCommand(eq(9L), eq("QUERY_ENV_SENSOR"), eq("all"), any(), eq("operator-one")))
            .thenReturn(Map.of("commandNo", "CMD-ENV"));

        Map<String, Object> result = controller.refresh(9L, () -> "operator-one");

        verify(commandDispatchService).dispatchDtuCommand(eq(9L), eq("QUERY_DTU_STATUS"), eq("dtu"), any(), eq("operator-one"));
        verify(commandDispatchService).dispatchDtuCommand(eq(9L), eq("QUERY_ENV_SENSOR"), eq("all"), any(), eq("operator-one"));
        assertThat(result.get("statusCommand")).isEqualTo(Map.of("commandNo", "CMD-STATUS"));
        assertThat(result.get("envCommand")).isEqualTo(Map.of("commandNo", "CMD-ENV"));
    }

    @Test
    void trendBuildsExecutableSqlWithRequiredWhitespace() {
        controller.trend(9L, "1h", null);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).queryForList(sqlCaptor.capture(), eq(9L));
        String hardwareSql = sqlCaptor.getAllValues().get(0);
        String environmentSql = sqlCaptor.getAllValues().get(1);

        assertThat(hardwareSql).contains("select date_trunc('minute', sample_time)");
        assertThat(hardwareSql).contains("now() - interval '1 hour'");
        assertThat(hardwareSql).contains("generate_series", "interval '1 minute'", "group by 1");
        assertThat(hardwareSql).doesNotContain("selectdate_trunc", "-interval", "'1 hour'group");
        assertThat(environmentSql).contains("select date_trunc('minute', coalesce(sensor_update_time, created_at))");
        assertThat(environmentSql).doesNotContain("selectdate_trunc", "-interval", "'1 hour'group");
    }

    @Test
    void trendWithoutEndAlignsWindowToNowAndFiltersByLowerBound() {
        controller.trend(9L, "1h", null);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).queryForList(sqlCaptor.capture(), eq(9L));
        String hardwareSql = sqlCaptor.getAllValues().get(0);

        // 缺省窗口右端为 now()，向后兼容
        assertThat(hardwareSql).contains("now() - interval '1 hour'");
        assertThat(hardwareSql).contains("date_trunc('minute', now())");
        // 过滤改为 [lowerBound, end) 闭开区间
        assertThat(hardwareSql).contains("sample_time >= now() - interval '1 hour' and sample_time < date_trunc('minute', now())");
    }

    @Test
    void trendWithEndEpochUsesSpecifiedWindowForHistoryNavigation() {
        controller.trend(9L, "1h", 1_718_092_800_000L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).queryForList(sqlCaptor.capture(), eq(9L));
        String hardwareSql = sqlCaptor.getAllValues().get(0);

        // 传入 end 时窗口锚定在 to_timestamp(end)，对齐到分钟桶
        assertThat(hardwareSql).contains("date_trunc('minute', to_timestamp(1718092800000 / 1000.0))");
        assertThat(hardwareSql).contains("sample_time >= date_trunc('minute', to_timestamp(1718092800000 / 1000.0)) - interval '1 hour'");
        assertThat(hardwareSql).contains("sample_time < date_trunc('minute', to_timestamp(1718092800000 / 1000.0))");
        // 不再回退到 now()
        assertThat(hardwareSql).doesNotContain("now() -");
    }

    @Test
    void trendWithEndOnDailyRangeAlignsToHourBuckets() {
        controller.trend(9L, "24h", 1_718_092_800_000L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).queryForList(sqlCaptor.capture(), eq(9L));
        String hardwareSql = sqlCaptor.getAllValues().get(0);

        assertThat(hardwareSql).contains("date_trunc('hour', to_timestamp(1718092800000 / 1000.0))");
        assertThat(hardwareSql).contains("interval '24 hours'");
        assertThat(hardwareSql).contains("sample_time < date_trunc('hour', to_timestamp(1718092800000 / 1000.0))");
    }
}
