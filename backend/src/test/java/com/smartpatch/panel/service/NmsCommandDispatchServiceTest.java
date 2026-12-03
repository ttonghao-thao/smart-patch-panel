package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.CommandMqttService;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class NmsCommandDispatchServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CommandMqttService commandMqttService = org.mockito.Mockito.mock(CommandMqttService.class);
    private final MqttClientConfigService mqttClientConfigService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final MqttStatusCommandTracker statusCommandTracker = org.mockito.Mockito.mock(MqttStatusCommandTracker.class);
    private final NmsCommandDispatchService service = new NmsCommandDispatchService(
        jdbcTemplate,
        objectMapper,
        commandMqttService,
        mqttClientConfigService,
        statusCommandTracker, org.mockito.Mockito.mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class)
    );

    @Test
    void dispatchDtuCommandCarriesCustomerAndDtuCodeForMqttTopicResolution() throws Exception {
        when(jdbcTemplate.queryForMap("select id, code, customer_id from dtu_controllers where id = ?", 8L))
            .thenReturn(Map.of("id", 8L, "code", "DTU_200", "customer_id", "TENANT_A"));
        when(mqttClientConfigService.isCustomerAllowed("TENANT_A")).thenReturn(true);
        when(jdbcTemplate.queryForObject(eq("select id from commands where command_no = ?"), eq(Long.class), any(String.class))).thenReturn(19L);
        when(commandMqttService.publishCommand(19L)).thenReturn(Map.of("mqttTopic", "线架系统/TENANT_A/dtu/DTU_200/control"));

        ObjectNode params = objectMapper.createObjectNode();
        Map<String, Object> result = service.dispatchDtuCommand(8L, "QUERY_ENV_SENSOR", "dtu", params, "operator");

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(eq("""
                insert into commands(command_no, command_type, target_type, target_id, payload, status, issued_by, created_at, updated_at)
                values (?, ?, ?, ?, ?, 'pending', ?, now(), now())
                """),
            any(String.class),
            eq("QUERY_ENV_SENSOR"),
            eq("DTU"),
            eq(8L),
            payloadCaptor.capture(),
            eq("operator")
        );
        assertThat(objectMapper.readTree(payloadCaptor.getValue()).get("customer_id").asText()).isEqualTo("TENANT_A");
        assertThat(objectMapper.readTree(payloadCaptor.getValue()).get("dtu_id").asText()).isEqualTo("DTU_200");
        assertThat(result.get("commandId")).isEqualTo(19L);
    }

    @Test
    void dispatchDtuCommandRejectsDtuWithoutCustomerId() {
        Map<String, Object> dtu = new HashMap<>();
        dtu.put("id", 9L);
        dtu.put("code", "DTU_300");
        dtu.put("customer_id", " ");
        when(jdbcTemplate.queryForMap("select id, code, customer_id from dtu_controllers where id = ?", 9L))
            .thenReturn(dtu);

        assertThatThrownBy(() -> service.dispatchDtuCommand(9L, "QUERY_DTU_STATUS", "dtu", objectMapper.createObjectNode(), "operator"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);

        verify(commandMqttService, never()).publishCommand(any());
    }

    @Test
    void legacyPanelLedEntryAlsoRejectsModesOutsideProtocol() {
        assertThatThrownBy(() -> service.dispatchPanelPortLed(4L, 6L, "STEADY_RED", "admin"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);

        verify(commandMqttService, never()).publishCommand(any());
    }

    @Test
    void mappingSyncIsPendingUntilTheMatchingDtuResponseConfirmsIt() {
        when(jdbcTemplate.queryForMap("select id, code, customer_id from dtu_controllers where id = ?", 8L))
            .thenReturn(Map.of("id", 8L, "code", "DTU_200", "customer_id", "TENANT_A"));
        when(mqttClientConfigService.isCustomerAllowed("TENANT_A")).thenReturn(true);
        when(jdbcTemplate.queryForObject(eq("select id from commands where command_no = ?"), eq(Long.class), any(String.class))).thenReturn(19L);
        when(jdbcTemplate.queryForObject(
            eq("select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?"),
            eq(Long.class), eq(8L), eq("PANEL_01"), eq(6)
        )).thenReturn(41L);
        when(jdbcTemplate.queryForObject(contains("returning mapping_version"), eq(Long.class),
            eq("32E59506090104E0"), eq("32E59506090104E0"), eq(41L))).thenReturn(3L);
        when(commandMqttService.publishCommand(19L)).thenReturn(Map.of("mqttTopic", "线架系统/TENANT_A/dtu/DTU_200/control"));
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", 6);
        params.put("jumper_uid", "32E59506090104E0");

        service.dispatchDtuCommand(8L, "SYNC_PORT_MAPPING", "PANEL_01", params, "operator");

        verify(jdbcTemplate).update(contains("insert into nms_mapping_sync_targets"), eq(19L), eq(41L), eq("32E59506090104E0"), eq(3L));
        verify(jdbcTemplate).update(contains("mapping_sync_status = case when"), eq(19L));
    }
}
