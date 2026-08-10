package com.smartpatch.panel.rack;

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

class MqttActualLinkReconciliationServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final RackEventPublisher eventPublisher = org.mockito.Mockito.mock(RackEventPublisher.class);
    private final MqttActualLinkReconciliationService service = new MqttActualLinkReconciliationService(jdbcTemplate, eventPublisher);

    @Test
    void createsActualLinkOnlyWhenUidResolvesToExactlyTwoInstalledPorts() {
        when(jdbcTemplate.queryForList(contains("from dtu_panels panel"), eq(1), eq(8L), eq("PANEL_A")))
            .thenReturn(List.of(Map.of("port_id", 101L, "rack_id", 3L)));
        when(jdbcTemplate.queryForList(contains("from dtu_port_states state"), eq(3L), eq("32E59506090104E0")))
            .thenReturn(List.of(Map.of("port_id", 101L), Map.of("port_id", 202L)));
        when(jdbcTemplate.queryForObject(contains("select count(*) from actual_port_links"), eq(Integer.class), eq(3L), eq(101L), eq(202L), eq(202L), eq(101L)))
            .thenReturn(0);

        service.reconcilePanelPort(8L, "PANEL_A", 1, "32E59506090104E0", "JUMPER_STATUS", "jmp_001");

        verify(jdbcTemplate).update(contains("insert into actual_port_links"), eq(3L), eq(101L), eq(202L), eq("JUMPER_STATUS"), any(String.class));
        verify(eventPublisher).publish(eq(3L), eq("LINK_CHANGED"), any());
    }

    @Test
    void doesNotInventPeerWhenUidAppearsOnOnlyOnePort() {
        when(jdbcTemplate.queryForList(contains("from dtu_panels panel"), eq(1), eq(8L), eq("PANEL_A")))
            .thenReturn(List.of(Map.of("port_id", 101L, "rack_id", 3L)));
        when(jdbcTemplate.queryForList(contains("from dtu_port_states state"), eq(3L), eq("32E59506090104E0")))
            .thenReturn(List.of(Map.of("port_id", 101L)));

        service.reconcilePanelPort(8L, "PANEL_A", 1, "32E59506090104E0", "JUMPER_STATUS", "jmp_001");

        verify(jdbcTemplate, never()).update(contains("insert into actual_port_links"), any(), any(), any(), any(), any());
    }
}
