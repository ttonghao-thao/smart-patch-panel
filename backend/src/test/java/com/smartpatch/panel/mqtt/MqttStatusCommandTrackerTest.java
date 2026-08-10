package com.smartpatch.panel.mqtt;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttStatusCommandTrackerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final MqttStatusCommandTracker tracker = new MqttStatusCommandTracker(jdbcTemplate);

    @Test
    void registersOneExpectationForAggregateJumperQuery() {
        when(jdbcTemplate.queryForObject(contains("from commands"), eq(Integer.class), eq(8L), eq("QUERY_JUMPER_STATUS"), eq(19L))).thenReturn(0);

        tracker.register(19L, 8L, "QUERY_JUMPER_STATUS", "all");

        verify(jdbcTemplate).update(contains("insert into command_status_expectations"), eq(19L), eq(MqttStatusCommandTracker.JUMPER_STATUS), eq(null));
    }

    @Test
    void registersEachActivePanelForAllPanelStatusQuery() {
        when(jdbcTemplate.queryForObject(contains("from commands"), eq(Integer.class), eq(8L), eq("READ_PANEL_STATUS"), eq(19L))).thenReturn(0);
        when(jdbcTemplate.queryForList(contains("from dtu_panels"), eq(String.class), eq(8L))).thenReturn(List.of("PANEL_A", "PANEL_B"));

        tracker.register(19L, 8L, "READ_PANEL_STATUS", "all");

        verify(jdbcTemplate).update(contains("insert into command_status_expectations"), eq(19L), eq(MqttStatusCommandTracker.PANEL_STATUS), eq("PANEL_A"));
        verify(jdbcTemplate).update(contains("insert into command_status_expectations"), eq(19L), eq(MqttStatusCommandTracker.PANEL_STATUS), eq("PANEL_B"));
    }

    @Test
    void completesCommandOnlyAfterLastExpectedStatusResponse() {
        when(jdbcTemplate.queryForList(contains("from command_status_expectations expectation"), eq(8L), eq(MqttStatusCommandTracker.PANEL_STATUS), eq("PANEL_A")))
            .thenReturn(List.of(Map.of("expectation_id", 21L, "command_id", 19L)));
        when(jdbcTemplate.update(contains("set fulfilled_at"), eq("pst_001"), eq(21L))).thenReturn(1);
        when(jdbcTemplate.queryForObject(contains("command_id = ? and fulfilled_at is null"), eq(Integer.class), eq(19L))).thenReturn(0);
        when(jdbcTemplate.queryForObject(contains("command_status_expectations where command_id = ?\n"), eq(Integer.class), eq(19L))).thenReturn(1);

        tracker.complete(8L, MqttStatusCommandTracker.PANEL_STATUS, "PANEL_A", "pst_001");

        verify(jdbcTemplate).update(contains("set status = 'success'"), any(String.class), eq(19L));
    }

    @Test
    void ignoresPeriodicStatusWhenNoQueryIsWaiting() {
        when(jdbcTemplate.queryForList(contains("from command_status_expectations expectation"), eq(8L), eq(MqttStatusCommandTracker.DTU_STATUS), eq(null)))
            .thenReturn(List.of());

        tracker.complete(8L, MqttStatusCommandTracker.DTU_STATUS, null, "status_001");

        verify(jdbcTemplate, never()).update(contains("set fulfilled_at"), any(), any());
    }
}
