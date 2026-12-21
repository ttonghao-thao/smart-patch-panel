package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class PortOverviewRealtimeServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final PortOverviewEventBroadcaster broadcaster = org.mockito.Mockito.mock(PortOverviewEventBroadcaster.class);
    private final PortOverviewRealtimeService service = new PortOverviewRealtimeService(jdbcTemplate, broadcaster, org.mockito.Mockito.mock(com.smartpatch.panel.rack.RackEventPublisher.class));

    @Test
    void resolvesPanelDeviceAndBroadcastsOnlyLightweightInvalidationData() {
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), eq(7L), eq("PANEL_001")))
            .thenReturn(List.of(41L));

        service.onChanged(PortOverviewChanged.panel(
            "PANEL_STATUS", 7L, "PANEL_001", List.of(1, 2, 3), 1718092800000L
        ));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(broadcaster).broadcast(payload.capture());
        assertThat(payload.getValue())
            .containsEntry("type", "PANEL_STATUS")
            .containsEntry("sourceTimestamp", 1718092800000L);
        assertThat(payload.getValue().get("deviceIds")).isEqualTo(List.of(41L));
        assertThat(payload.getValue().get("portIds")).isEqualTo(List.of(1, 2, 3));
        assertThat(payload.getValue()).doesNotContainKeys("ports", "jumperUid", "mqttStatus");
    }
}
