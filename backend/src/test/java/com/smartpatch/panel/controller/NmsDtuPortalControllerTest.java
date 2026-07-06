package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsTopologyService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsDtuPortalControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsTopologyService topologyService = org.mockito.Mockito.mock(NmsTopologyService.class);
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final MqttClientConfigService mqttClientConfigService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final NmsDtuPortalController controller = new NmsDtuPortalController(
        jdbcTemplate,
        topologyService,
        commandDispatchService,
        mqttClientConfigService,
        new ObjectMapper()
    );

    @Test
    void bindLocationStoresRackAndUPositionThenReturnsDerivedLocation() {
        when(jdbcTemplate.queryForMap(any(String.class), eq(3L))).thenReturn(Map.of(
            "rack_id", 3L,
            "rack_code", "RACK-001",
            "rack_name", "核心机柜",
            "capacity_u", 42
        ));
        when(jdbcTemplate.update("update dtu_controllers set rack_id = ?, u_position = ?, updated_at = now() where id = ?", 3L, 12, 9L))
            .thenReturn(1);
        when(jdbcTemplate.queryForMap(any(String.class), eq(9L))).thenReturn(Map.of(
            "id", 9L,
            "code", "DTU-001",
            "building_name", "研发楼",
            "floor_name", "1F 办公区",
            "room_name", "弱电间",
            "rack_name", "核心机柜",
            "u_position", 12,
            "display_location", "研发楼｜1F 办公区｜103 / 弱电间｜RACK-001 / 核心机柜｜U12"
        ));

        Map<String, Object> result = controller.bindLocation(9L, Map.of("rackId", 3L, "uPosition", 12));

        verify(jdbcTemplate).update("update dtu_controllers set rack_id = ?, u_position = ?, updated_at = now() where id = ?", 3L, 12, 9L);
        assertThat(result.get("display_location")).isEqualTo("研发楼｜1F 办公区｜103 / 弱电间｜RACK-001 / 核心机柜｜U12");
    }
}
