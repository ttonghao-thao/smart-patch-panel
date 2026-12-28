package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class ReportControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ReportController controller = new ReportController(jdbcTemplate);

    @Test
    void patchPortUsageOnlyCountsConfiguredPatchPanelPorts() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
            .thenReturn(List.of(Map.of("status", "FREE", "count", 12)));

        Map<String, Object> result = controller.report("patch-port-usage", "", null, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue())
            .contains("join devices", "device_type in ('ELECTRONIC_PATCH_PANEL','PASSIVE_PATCH_PANEL')")
            .doesNotContain("from ports group by");
        assertThat(result)
            .containsEntry("semantics", "CURRENT_INVENTORY")
            .containsEntry("dateEnabled", false);
    }

    @Test
    void currentInventoryRejectsMisleadingDateFilters() {
        assertThatThrownBy(() -> controller.report("assets", null, "2026-08-01", "2026-08-31"))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST))
            .hasMessageContaining("当前存量");
    }

    @Test
    void commandPeriodUsesCreatedDateAndInclusiveEndDay() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        Map<String, Object> result = controller.report("commands", "DTU-1", "2026-08-01", "2026-08-31");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForList(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains(
            "c.created_at >= ?::date",
            "c.created_at < (?::date + interval '1 day')"
        );
        assertThat(args.getValue()).containsExactly("%dtu-1%", "2026-08-01", "2026-08-31");
        assertThat(result)
            .containsEntry("semantics", "PERIOD_EVENTS")
            .containsEntry("dateField", "created_at");
    }

    @Test
    void portAlertPeriodUsesFirstOccurrenceAndPortSources() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        controller.report("port-alerts", null, "2026-08-01", null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains(
            "a.source_type in ('PATCH_PANEL_PORT', 'DEVICE_PORT')",
            "a.first_seen_at >= ?::date"
        );
    }

    @Test
    void drilldownReusesKeywordAndEventDateFilters() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbcTemplate.queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(Long.class), any(Object[].class)))
            .thenReturn(101L);

        Map<String, Object> result = controller.drilldown(
            "commands", "status", "FAILED", "DTU-1", "2026-08-01", "2026-08-31", 2, 50
        );

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForList(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains(
            "lower(c.status) = lower(?)",
            "c.created_at >= ?::date",
            "c.created_at < (?::date + interval '1 day')",
            "order by c.created_at desc, c.id desc limit ? offset ?"
        );
        assertThat(args.getValue()).containsExactly("FAILED", "%dtu-1%", "2026-08-01", "2026-08-31", 50, 50L);
        assertThat(result)
            .containsEntry("total", 101L)
            .containsEntry("page", 2)
            .containsEntry("size", 50)
            .containsEntry("pages", 3L);
    }

    @Test
    void drilldownRejectsInvalidPagination() {
        assertThatThrownBy(() -> controller.drilldown(
            "links", "status", "ACTIVE", null, null, null, 0, 20
        ))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("页码");
    }
}
