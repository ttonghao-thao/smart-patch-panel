package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ScreenControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ScreenController controller = new ScreenController(jdbcTemplate);

    @Test
    void overviewReturnsDatabaseBackedOperationsMetricsAndActiveAlerts() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            if (sql.contains("sum(greatest")) return 96L;
            if (sql.contains("from buildings")) return 2L;
            if (sql.contains("from floors")) return 7L;
            if (sql.contains("from rooms")) return 11L;
            if (sql.contains("from racks")) return 8L;
            if (sql.contains("from devices") && sql.contains("'DTU'")) return 4L;
            if (sql.contains("from devices") && sql.contains("'ELECTRONIC_PATCH_PANEL'")) return 5L;
            if (sql.contains("from devices") && sql.contains("'SWITCH'")) return 6L;
            if (sql.contains("from dtu_controllers") && sql.contains("archived = false") && sql.contains("upper(online_status)")) return 3L;
            if (sql.contains("from dtu_controllers") && sql.contains("archived = false")) return 4L;
            if (sql.contains("from nms_patch_panel_ports") && sql.contains("alarm_active")) return 2L;
            if (sql.contains("from nms_patch_panel_ports")) return 33L;
            if (sql.contains("from info_points") && sql.contains("IMPORTANT")) return 5L;
            if (sql.contains("from info_points") && sql.contains("NORMAL")) return 45L;
            if (sql.contains("from info_points")) return 50L;
            return 0L;
        });
        List<Map<String, Object>> alerts = List.of(Map.of(
            "id", 9L,
            "alert_no", "AL-009",
            "severity", "CRITICAL",
            "title", "配线架非法断开",
            "lifecycle_status", "ACTIVE"
        ));
        when(jdbcTemplate.queryForList(contains("limit 10"))).thenReturn(alerts);
        when(jdbcTemplate.queryForList(contains("group by upper(severity)"))).thenReturn(List.of(
            Map.of("severity", "CRITICAL", "total", 1L), Map.of("severity", "WARNING", "total", 14L)
        ));
        when(jdbcTemplate.queryForList(contains("from buildings b"))).thenReturn(List.of(Map.of(
            "id", 2L, "name", "研发大厦", "dtu_total", 3L, "dtu_online", 2L, "alert_count", 1L
        )));

        Map<String, Object> result = controller.overview();

        Map<?, ?> assets = (Map<?, ?>) result.get("assets");
        assertThat(assets.get("buildings")).isEqualTo(2L);
        assertThat(assets.get("floors")).isEqualTo(7L);
        assertThat(assets.get("rooms")).isEqualTo(11L);
        assertThat(assets.get("racks")).isEqualTo(8L);
        assertThat(assets.get("dtus")).isEqualTo(4L);
        assertThat(assets.get("patchPanels")).isEqualTo(5L);
        assertThat(assets.get("switches")).isEqualTo(6L);
        assertThat(assets.get("infoPoints")).isEqualTo(50L);
        assertThat(assets.containsKey("devices")).isFalse();

        Map<?, ?> dtuUsage = (Map<?, ?>) result.get("dtuUsage");
        assertThat(dtuUsage.get("online")).isEqualTo(3L);
        assertThat(dtuUsage.get("total")).isEqualTo(4L);

        Map<?, ?> portUsage = (Map<?, ?>) result.get("patchPanelPortUsage");
        assertThat(portUsage.get("used")).isEqualTo(33L);
        assertThat(portUsage.get("free")).isEqualTo(63L);
        assertThat(portUsage.get("abnormal")).isEqualTo(2L);
        assertThat(portUsage.get("total")).isEqualTo(96L);

        Map<?, ?> infoPoints = (Map<?, ?>) result.get("infoPointSummary");
        assertThat(infoPoints.get("normal")).isEqualTo(45L);
        assertThat(infoPoints.get("important")).isEqualTo(5L);
        assertThat(result.get("activeAlerts")).isEqualTo(alerts);
        assertThat(result.get("alertSummary")).isEqualTo(Map.of("total", 15L, "bySeverity", Map.of("CRITICAL", 1L, "WARNING", 14L)));
        assertThat(((List<?>) result.get("buildings")).get(0)).isEqualTo(Map.of(
            "id", 2L, "name", "研发大厦", "dtu_total", 3L, "dtu_online", 2L, "alert_count", 1L
        ));
        assertThat(result).containsKeys("buildings", "latestEvents", "todayChanges", "generatedAt");
    }

    @Test
    void digitalTwinReturnsRealBuildingFloorRoomAndRackHierarchy() {
        when(jdbcTemplate.queryForList(contains("from buildings where id = ?"), eq(2L))).thenReturn(List.of(Map.of(
            "id", 2L,
            "code", "B02",
            "name", "研发大厦"
        )));
        when(jdbcTemplate.queryForList(contains("from floors f"), eq(2L))).thenReturn(List.of(Map.of(
            "id", 11L,
            "floor_no", 3,
            "name", "3F",
            "room_count", 2L,
            "rack_count", 1L,
            "device_count", 8L,
            "dtu_total", 1L,
            "dtu_online", 1L,
            "alert_count", 0L
        )));
        when(jdbcTemplate.queryForList(contains("from rooms rm"), eq(11L))).thenReturn(List.of(Map.of(
            "id", 21L,
            "code", "ER-301",
            "name", "三层机房",
            "wiring_room", true,
            "normal_room", false,
            "rack_count", 1L
        )));
        when(jdbcTemplate.queryForList(contains("group by rack_id"), eq(2L))).thenReturn(List.of(Map.of(
            "rack_id", 31L, "total", 3L
        )));
        when(jdbcTemplate.queryForList(contains("from racks r"), eq(11L))).thenReturn(List.of(Map.of(
            "id", 31L,
            "code", "R-301",
            "name", "核心机柜",
            "status", "ACTIVE",
            "room_id", 21L,
            "room_name", "三层机房",
            "device_count", 8L,
            "dtu_total", 1L,
            "dtu_online", 1L,
            "alert_count", 0L
        )));

        Map<String, Object> result = controller.digitalTwin(2L);

        assertThat(((Map<?, ?>) result.get("building")).get("name")).isEqualTo("研发大厦");
        List<?> floors = (List<?>) result.get("floors");
        assertThat(floors).hasSize(1);
        Map<?, ?> floor = (Map<?, ?>) floors.get(0);
        assertThat((List<?>) floor.get("rooms")).hasSize(1);
        List<?> racks = (List<?>) floor.get("racks");
        assertThat(racks).hasSize(1);
        assertThat(floor.get("alert_count")).isEqualTo(3L);
        assertThat(((Map<?, ?>) racks.get(0)).get("alert_count")).isEqualTo(3L);
    }
}
