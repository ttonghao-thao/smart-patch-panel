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
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttRuntimeConfig;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.ControlInterfaceTestService.CommandRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class ControlInterfaceTestServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final MqttClientConfigService mqttClientConfigService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final MqttStatusCommandTracker statusCommandTracker = org.mockito.Mockito.mock(MqttStatusCommandTracker.class);
    private final ControlInterfaceTestService service = new ControlInterfaceTestService(
        jdbcTemplate,
        objectMapper,
        commandDispatchService,
        mqttClientConfigService,
        auditService,
        statusCommandTracker
    );

    @Test
    void optionsExposeOnlyNonOtaProtocolCommandsAndRealDtuRecords() {
        when(mqttClientConfigService.current()).thenReturn(new MqttRuntimeConfig(
            true, "tcp://broker:1883", "portal", "", "", "线架系统", "", 0, List.of(), 1, 60, true, false
        ));
        when(jdbcTemplate.queryForList(contains("from dtu_controllers"))).thenReturn(List.of(Map.of(
            "id", 8L, "dtu_id", "DTU_200", "customer_id", "TENANT_A"
        )));

        Map<String, Object> result = service.options();

        assertThat(result.get("mqttEnabled")).isEqualTo(true);
        assertThat(result.get("rootTopic")).isEqualTo("线架系统");
        assertThat(String.valueOf(result.get("commands")))
            .contains("SET_PORT_LED", "SYNC_ALL_MAPPING", "REBOOT")
            .doesNotContain("OTA_UPGRADE");
        assertThat(result.get("dtus")).isEqualTo(List.of(Map.of(
            "id", 8L, "dtu_id", "DTU_200", "customer_id", "TENANT_A"
        )));
    }

    @Test
    void dispatchesLedCommandOnlyForPanelAndPortBelongingToSelectedDtu() {
        stubDtu();
        when(jdbcTemplate.queryForObject(contains("from dtu_panels where"), eq(Integer.class), eq(8L), eq("PANEL_01")))
            .thenReturn(1);
        when(jdbcTemplate.queryForObject(
            contains("exists (select 1 from ports"), eq(Integer.class), eq(8L), eq("PANEL_01"), eq(5), eq(5), eq(5)
        )).thenReturn(1);
        when(commandDispatchService.dispatchDtuCommand(eq(8L), eq("SET_PORT_LED"), eq("PANEL_01"), any(), eq("admin")))
            .thenReturn(Map.of("commandNo", "NMS-001"));
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", 5);
        params.put("led_mode", "BLINK_RED");

        Map<String, Object> result = service.execute(
            new CommandRequest(8L, "SET_PORT_LED", "PANEL_01", params), "admin"
        );

        ArgumentCaptor<ObjectNode> paramsCaptor = ArgumentCaptor.forClass(ObjectNode.class);
        verify(commandDispatchService).dispatchDtuCommand(
            eq(8L), eq("SET_PORT_LED"), eq("PANEL_01"), paramsCaptor.capture(), eq("admin")
        );
        assertThat(paramsCaptor.getValue().get("port_id").asInt()).isEqualTo(5);
        assertThat(paramsCaptor.getValue().get("led_mode").asText()).isEqualTo("BLINK_RED");
        assertThat(result.get("commandNo")).isEqualTo("NMS-001");
        verify(auditService).log(
            eq("admin"), eq("MQTT_CONTROL_TEST"), eq("DTU"), eq(8L), any(), eq("SUCCESS"), contains("等待 DTU 响应")
        );
    }

    @Test
    void topologyMergesOnlyPersistedAssetObservedAndNmsPorts() {
        stubDtu();
        when(jdbcTemplate.queryForList(contains("from dtu_panels"), eq(8L))).thenReturn(List.of(Map.of(
            "panel_id", "PANEL_01",
            "online", true
        )));
        when(jdbcTemplate.queryForList(contains("join ports port"), eq(8L), eq("PANEL_01"))).thenReturn(List.of(Map.of(
            "port_id", 1,
            "port_name", "P1"
        )));
        when(jdbcTemplate.queryForList(contains("from dtu_port_states state"), eq(8L), eq("PANEL_01"))).thenReturn(List.of(Map.of(
            "port_id", 1,
            "port_name", "P1",
            "status", "CONNECTED",
            "actual_jumper_uid", "UID-001"
        )));
        when(jdbcTemplate.queryForList(contains("from nms_patch_panel_ports"), eq(8L), eq("PANEL_01"))).thenReturn(List.of(Map.of(
            "port_id", 2,
            "port_name", "P2",
            "status", "FREE"
        )));

        Map<String, Object> result = service.topology(8L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> panels = (List<Map<String, Object>>) result.get("panels");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ports = (List<Map<String, Object>>) panels.get(0).get("ports");
        assertThat(ports).hasSize(2);
        assertThat(ports.get(0))
            .containsEntry("port_id", 1)
            .containsEntry("status", "CONNECTED")
            .containsEntry("actual_jumper_uid", "UID-001");
        assertThat(ports.get(1)).containsEntry("port_id", 2).containsEntry("port_name", "P2");
    }

    @Test
    void rejectsPortThatDoesNotComeFromRealPanelData() {
        stubDtu();
        when(jdbcTemplate.queryForObject(contains("from dtu_panels where"), eq(Integer.class), eq(8L), eq("PANEL_01")))
            .thenReturn(1);
        when(jdbcTemplate.queryForObject(
            contains("exists (select 1 from ports"), eq(Integer.class), eq(8L), eq("PANEL_01"), eq(99), eq(99), eq(99)
        )).thenReturn(0);
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", 99);
        params.put("jumper_uid", "JUMPER-001");

        assertThatThrownBy(() -> service.execute(
            new CommandRequest(8L, "SYNC_PORT_MAPPING", "PANEL_01", params), "admin"
        ))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST))
            .hasMessageContaining("真实端口");

        verify(commandDispatchService, never()).dispatchDtuCommand(any(), any(), any(), any(), any());
    }

    @Test
    void canonicalizesBulkMappingsWithRealPanelPortsAndNullableJumperUid() {
        stubDtu();
        when(jdbcTemplate.queryForObject(contains("from dtu_panels where"), eq(Integer.class), eq(8L), eq("PANEL_01")))
            .thenReturn(1);
        when(jdbcTemplate.queryForObject(
            contains("exists (select 1 from ports"), eq(Integer.class), eq(8L), eq("PANEL_01"), eq(7), eq(7), eq(7)
        )).thenReturn(1);
        when(commandDispatchService.dispatchDtuCommand(eq(8L), eq("SYNC_ALL_MAPPING"), eq("all"), any(), eq("admin")))
            .thenReturn(Map.of("commandNo", "NMS-BULK-001"));
        ObjectNode params = objectMapper.createObjectNode();
        ObjectNode mapping = params.putArray("mappings").addObject();
        mapping.put("panel_id", "PANEL_01");
        mapping.put("port_id", 7);
        mapping.put("jumper_uid", "");

        service.execute(new CommandRequest(8L, "SYNC_ALL_MAPPING", "ignored", params), "admin");

        ArgumentCaptor<ObjectNode> paramsCaptor = ArgumentCaptor.forClass(ObjectNode.class);
        verify(commandDispatchService).dispatchDtuCommand(
            eq(8L), eq("SYNC_ALL_MAPPING"), eq("all"), paramsCaptor.capture(), eq("admin")
        );
        assertThat(paramsCaptor.getValue().at("/mappings/0/panel_id").asText()).isEqualTo("PANEL_01");
        assertThat(paramsCaptor.getValue().at("/mappings/0/port_id").asInt()).isEqualTo(7);
        assertThat(paramsCaptor.getValue().at("/mappings/0/jumper_uid").isNull()).isTrue();
    }

    @Test
    void rejectsOtaUpgradeBecauseItBelongsToFirmwareMenu() {
        assertThatThrownBy(() -> service.execute(
            new CommandRequest(8L, "OTA_UPGRADE", "dtu", objectMapper.createObjectNode()), "admin"
        ))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("固件升级菜单");

        verify(jdbcTemplate, never()).queryForMap(any(String.class), any());
        verify(commandDispatchService, never()).dispatchDtuCommand(any(), any(), any(), any(), any());
    }

    @Test
    void commandStatusExposesTerminalStateLogsAndResponsePayloads() {
        var responses = objectMapper.createArrayNode();
        responses.addObject()
            .put("topic", "线架系统/TENANT_A/patchpanel/DTU_200/PANEL_01/status")
            .put("payloadText", "{\n  \"payload\": {\"panel_id\": \"PANEL_01\", \"ports\": []}\n}");
        responses.addObject()
            .put("topic", "线架系统/TENANT_A/patchpanel/DTU_200/PANEL_02/status")
            .put("payloadText", "{\n  \"payload\": {\"panel_id\": \"PANEL_02\", \"ports\": []}\n}");
        when(jdbcTemplate.queryForMap(contains("from commands"), eq(true), eq(8L))).thenReturn(row(
            "id", 8L,
            "command_no", "NMS-001",
            "command_type", "READ_PANEL_STATUS",
            "status", "success",
            "result_message", "收到 PATCH_PANEL_STATUS 状态响应（2/2）",
            "error_code", null,
            "error_message", null,
            "published_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:00"),
            "responded_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:03"),
            "finished_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:03"),
            "responses", responses.toString()
        ));
        when(jdbcTemplate.queryForList(contains("from command_logs"), eq(8L))).thenReturn(List.of(
            row("status", "running", "message", "MQTT command published", "created_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:00")),
            row("status", "success", "message", "收到 PATCH_PANEL_STATUS 状态响应（2/2）", "created_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:03"))
        ));

        Map<String, Object> result = service.commandStatusWithResponses(8L);

        assertThat(result.get("commandId")).isEqualTo(8L);
        assertThat(result.get("commandNo")).isEqualTo("NMS-001");
        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("resultMessage")).isEqualTo("收到 PATCH_PANEL_STATUS 状态响应（2/2）");
        assertThat(result.get("terminal")).isEqualTo(true);
        assertThat(result.get("respondedAt")).isNotNull();
        assertThat(result.get("responses")).isEqualTo(responses);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> logs = (List<Map<String, Object>>) result.get("logs");
        assertThat(logs).hasSize(2);
        assertThat(logs.get(0)).containsEntry("status", "running");
        assertThat(logs.get(1)).containsEntry("status", "success");
    }

    @Test
    void commandStatusMarksRunningCommandAsNonTerminal() {
        when(jdbcTemplate.queryForMap(contains("from commands"), eq(true), eq(15L))).thenReturn(row(
            "id", 15L,
            "command_no", "NMS-002",
            "command_type", "REBOOT",
            "status", "running",
            "result_message", "MQTT command published",
            "error_code", null,
            "error_message", null,
            "published_at", java.sql.Timestamp.valueOf("2026-08-07 10:00:00"),
            "responded_at", null,
            "finished_at", null,
            "responses", "[]"
        ));
        when(jdbcTemplate.queryForList(contains("from command_logs"), eq(15L))).thenReturn(List.of());

        Map<String, Object> result = service.commandStatusWithResponses(15L);

        assertThat(result.get("status")).isEqualTo("running");
        assertThat(result.get("terminal")).isEqualTo(false);
        assertThat(result.get("errorCode")).isNull();
        assertThat(result.get("responses")).isEqualTo(objectMapper.createArrayNode());
    }

    @Test
    void commandStatusSummaryOmitsResponsePayloadsForPortOverview() {
        when(jdbcTemplate.queryForMap(contains("from commands"), eq(false), eq(15L))).thenReturn(row(
            "id", 15L, "command_no", "NMS-002", "command_type", "SET_PORT_LED", "status", "success"
        ));

        assertThat(service.commandStatus(15L))
            .containsEntry("status", "success")
            .doesNotContainKey("responses");
    }

    @Test
    void commandStatusReturnsNotFoundForUnknownCommand() {
        org.mockito.Mockito.doThrow(new EmptyResultDataAccessException(1))
            .when(jdbcTemplate).queryForMap(contains("from commands"), eq(true), eq(999L));

        assertThatThrownBy(() -> service.commandStatusWithResponses(999L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND))
            .hasMessageContaining("命令不存在");
    }

    private void stubDtu() {
        when(jdbcTemplate.queryForMap(contains("from dtu_controllers"), eq(8L))).thenReturn(Map.of(
            "id", 8L, "dtu_id", "DTU_200", "customer_id", "TENANT_A"
        ));
    }

    private static Map<String, Object> row(Object... keyValuePairs) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            map.put((String) keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }
}
