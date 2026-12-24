package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.phase2.AlertService;
import com.smartpatch.panel.rack.PlannedLinkVerificationService;
import com.smartpatch.panel.service.DeviceManagementService;
import com.smartpatch.panel.service.PortOverviewChanged;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttMessageProcessorTest {

    private static final String FIELD_REGISTER = """
        {
          "msg_id":"reg_1795489080799_99fc32",
          "timestamp":1795489080799,
          "dtu_id":"dtu_001",
          "type":"REGISTER",
          "payload":{
            "firmware_version":"v1.0.2",
            "hardware_version":"v1.0",
            "panel_count":2,
            "network_type":"ethernet",
            "signal_strength":null,
            "uptime":979534,
            "panels":[
              {"panel_id":"PANEL_dtu_001_1","address":1,"position":1,"panel_uid":"510012001100004c30313356"},
              {"panel_id":"PANEL_dtu_001_3","address":3,"position":2,"panel_uid":"590012001100004c30313356"}
            ],
            "discovery_request_id":null
          }
        }
        """;

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final AlertService alertService = org.mockito.Mockito.mock(AlertService.class);
    private final MqttClientConfigService configService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final MqttDiscoveryTracker discoveryTracker = org.mockito.Mockito.mock(MqttDiscoveryTracker.class);
    private final DeviceManagementService deviceManagementService = org.mockito.Mockito.mock(DeviceManagementService.class);
    private final MqttStatusCommandTracker statusCommandTracker = org.mockito.Mockito.mock(MqttStatusCommandTracker.class);
    private final PlannedLinkVerificationService plannedLinkVerificationService = org.mockito.Mockito.mock(PlannedLinkVerificationService.class);
    private final ApplicationEventPublisher applicationEventPublisher = org.mockito.Mockito.mock(ApplicationEventPublisher.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MqttMessageProcessor processor = new MqttMessageProcessor(
        jdbcTemplate,
        alertService,
        objectMapper,
        new MqttTopicRouter("线架系统"),
        configService,
        discoveryTracker,
        deviceManagementService,
        statusCommandTracker,
        plannedLinkVerificationService,
        applicationEventPublisher
    );

    MqttMessageProcessorTest() {
        when(configService.isCustomerAllowed(anyString())).thenReturn(true);
        when(jdbcTemplate.queryForObject(
            eq("select id from dtu_controllers where customer_id = ? and code = ?"),
            eq(Long.class),
            anyString(),
            anyString()
        )).thenReturn(7L);
    }

    @Test
    void panelEventUsesPayloadTimestampForOutOfOrderProtectionAndPublishesInvalidation() {
        String json = """
            {
              "msg_id":"evt_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"EVENT",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":5,
                "event_type":"CONNECT",
                "event_id":"evt_a1b2c3d4",
                "jumper_uid":"32E59506090104E0",
                "previous_jumper_uid":null
              }
            }
            """;

        processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json);

        verify(jdbcTemplate).update(
            contains("excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp"),
            eq(7L),
            eq("PANEL_001"),
            eq(5),
            eq("CONNECTED"),
            eq("32E59506090104E0"),
            eq(null),
            eq("evt_a1b2c3d4"),
            eq("CONNECTED"),
            eq("CONNECTED"),
            eq(1718092800000L),
            eq(1718092800000L)
        );
        ArgumentCaptor<PortOverviewChanged> event = ArgumentCaptor.forClass(PortOverviewChanged.class);
        verify(applicationEventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().type()).isEqualTo("PORT_EVENT");
        assertThat(event.getValue().portIds()).containsExactly(5);
    }

    @Test
    void upsertsDiscoveredDtuRegisterAndPanelMappings() {
        String json = """
            {
              "msg_id":"reg_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"REGISTER",
              "payload":{
                "discovery_request_id":"discover_001",
                "firmware_version":"v1.2.3",
                "hardware_version":"v2.0",
                "panel_count":2,
                "network_type":"ethernet",
                "signal_strength":null,
                "uptime":3600000,
                "panels":[
                  {"panel_id":"PANEL_DTU_001_1","address":1,"position":1},
                  {"panel_id":"PANEL_DTU_001_2","address":2,"position":2}
                ]
              }
            }
            """;
        when(jdbcTemplate.queryForObject("select id from dtu_controllers where customer_id = ? and code = ?", Long.class, "CUST_001", "DTU_001")).thenReturn(7L);

        processor.process("线架系统/CUST_001/dtu/DTU_001/register", json);

        verify(jdbcTemplate).update(eq("""
            insert into mqtt_messages(topic, msg_id, customer_id, dtu_code, message_type, direction, payload)
            values (?, ?, ?, ?, ?, 'UPLINK', ?::jsonb)
            """), eq("线架系统/CUST_001/dtu/DTU_001/register"), eq("reg_001"), eq("CUST_001"), eq("DTU_001"), eq("REGISTER"), any(String.class));
        verify(jdbcTemplate, never()).update(contains("update dtu_panels set active = false"), any(Object[].class));
        verify(jdbcTemplate, never()).update(contains("update nms_patch_panels set online_status = 'OFFLINE'"), any(Object[].class));
        verify(jdbcTemplate).update(contains("record_source = 'MQTT'"), eq("DTU_001"), eq("CUST_001"), eq("DTU_001"), eq("v1.2.3"), eq("v2.0"), eq(2), eq("ethernet"), eq(null), eq(3600000L), eq("MQTT"), eq("discover_001"), eq("discover_001"), eq(1718092800000L));
        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq(null), eq("PANEL_DTU_001_1"), eq("7:1"), eq(1), eq(1), eq(true), eq(null), eq(null));
        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq(null), eq("PANEL_DTU_001_2"), eq("7:2"), eq(2), eq(2), eq(true), eq(null), eq(null));
        verify(jdbcTemplate).queryForObject(contains("insert into devices"), eq(Long.class), eq("PANEL_DTU_001_1"), eq("ELECTRONIC_PATCH_PANEL"), eq("CUST_001"));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), eq(null), eq(7L), eq(null), eq("PANEL_DTU_001_1"), eq(1), eq(true), eq(null), eq(null), eq("ONLINE"));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), eq(null), eq(7L), eq(null), eq("PANEL_DTU_001_2"), eq(2), eq(true), eq(null), eq(null), eq("ONLINE"));
    }

    @Test
    void acceptsFieldRegisterWithoutInterpretingExtraPanelUid() {
        Map<String, Object> result = processor.process("线架系统/default_customer/dtu/dtu_001/register", FIELD_REGISTER);

        assertThat(result).containsEntry("kind", "DTU_REGISTER").containsEntry("duplicate", false);
        verify(jdbcTemplate).update(contains("insert into dtu_controllers"), eq("dtu_001"), eq("default_customer"), eq("dtu_001"), eq("v1.0.2"), eq("v1.0"), eq(2), eq("ethernet"), eq(null), eq(979534L), eq("MQTT"), eq(null), eq(null), eq(1795489080799L));
        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq(null), eq("PANEL_dtu_001_3"), eq("7:3"), eq(3), eq(2), eq(true), eq(null), eq(null));
        verify(jdbcTemplate).queryForObject(contains("insert into nms_patch_panels"), eq(Long.class), eq(null), eq("PANEL_dtu_001_3"), eq("PANEL_dtu_001_3"), eq(7L), eq(null), eq(3), eq(2), eq("ONLINE"), eq(null), eq(null));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), eq(null), eq(7L), eq(null), eq("PANEL_dtu_001_3"), eq(3), eq(true), eq(null), eq(null), eq("ONLINE"));
        verify(jdbcTemplate).update(contains("insert into mqtt_messages"), eq("线架系统/default_customer/dtu/dtu_001/register"), eq("reg_1795489080799_99fc32"), eq("default_customer"), eq("dtu_001"), eq("REGISTER"), eq(FIELD_REGISTER));
        verify(discoveryTracker, never()).recordResponse(anyString(), anyString(), anyString(), anyString());
        verify(jdbcTemplate, never()).update(contains("panel_uid"), any(Object[].class));
        verify(jdbcTemplate, never()).queryForObject(contains("panel_uid"), eq(Long.class), any(Object[].class));
    }

    @ParameterizedTest
    @MethodSource("panelMessagesWithExtraFields")
    void ignoresUnknownFieldsAtEnvelopePayloadPanelAndPortLevels(String topic, String type, String payloadJson, String panelUidJson) throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("msg_id", "extra_001");
        root.put("timestamp", 1795489080799L);
        root.put("dtu_id", "DTU_001");
        root.put("type", type);
        root.putObject("vendor_envelope").put("version", 2);
        ObjectNode payload = (ObjectNode) objectMapper.readTree(payloadJson);
        root.set("payload", payload);
        payload.putArray("vendor_payload").add(true).add(3);
        ObjectNode panel = payload.has("panels") ? (ObjectNode) payload.get("panels").get(0) : payload;
        panel.set("panel_uid", objectMapper.readTree(panelUidJson));
        panel.putObject("vendor_panel").put("revision", "new");
        if (panel.has("ports")) {
            ((ObjectNode) panel.get("ports").get(0)).putObject("vendor_port").put("value", 1);
        }
        if (topic.contains("/jumper/")) {
            when(jdbcTemplate.queryForList(contains("returning device_id, address"), eq(7L), eq("PANEL_DTU_001_1")))
                .thenReturn(List.of(Map.of("device_id", 12L, "address", 1)));
        }

        Map<String, Object> result = processor.process(topic, root.toString());

        assertThat(result).containsEntry("duplicate", false);
        verify(jdbcTemplate).queryForObject(contains("insert into nms_patch_panels"), eq(Long.class), any(Object[].class));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), any(Object[].class));
        verify(jdbcTemplate, never()).update(contains("panel_uid"), any(Object[].class));
        verify(jdbcTemplate, never()).queryForObject(contains("panel_uid"), eq(Long.class), any(Object[].class));
    }

    @Test
    void jumperStatusRefreshesOnlyConfirmedPanelBindingsAndRetainsAllPortObservations() {
        when(jdbcTemplate.queryForList(contains("returning device_id, address"), eq(7L), eq("PANEL_001")))
            .thenReturn(List.of(Map.of("device_id", 12L, "address", 1)));

        processor.process("线架系统/CUST_001/jumper/DTU_001/status", """
            {
              "msg_id":"jmp_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{"panels":[
                {"panel_id":"PANEL_001","position":3,"address":99,
                 "ports":[{"port_id":1,"status":"CONNECTED","jumper_uid":"32E59506090104E0"}]},
                {"panel_id":"PANEL_002","position":4,
                 "ports":[{"port_id":2,"status":"DISCONNECTED","jumper_uid":null}]}
              ]}
            }
            """);

        ArgumentCaptor<String> bindingSql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(bindingSql.capture(), eq(7L), eq("PANEL_001"));
        assertThat(bindingSql.getValue()).contains("update dtu_panels", "where active = true and id = (",
            "where dtu_id = ? and panel_id = ? and active = true", "address is not null and device_id is not null");
        verify(jdbcTemplate, never()).update(contains("insert into dtu_panels"), any(Object[].class));
        verify(jdbcTemplate, never()).update(contains("identity_key <>"), any(Object[].class));
        verify(jdbcTemplate).queryForObject(contains("insert into nms_patch_panels"), eq(Long.class),
            eq(null), eq("PANEL_001"), eq("PANEL_001"), eq(7L), eq(12L), eq(1), eq(null), eq("ONLINE"), eq(null), eq(null));
        verify(jdbcTemplate).queryForObject(contains("insert into nms_patch_panels"), eq(Long.class), any(Object[].class));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), any(Object[].class));
        verify(jdbcTemplate, times(2)).update(contains("insert into nms_patch_panel_event_facts"), any(Object[].class));
        verify(jdbcTemplate, times(2)).update(contains("insert into dtu_port_states"), any(Object[].class));
        verify(jdbcTemplate).update(contains("insert into nms_patch_panel_ports"), any(Object[].class));
        verify(plannedLinkVerificationService).verifyForPanelPort(7L, "PANEL_001", 1, "JUMPER_STATUS");
        verify(plannedLinkVerificationService, never()).verifyForPanelPort(7L, "PANEL_002", 2, "JUMPER_STATUS");
        verify(applicationEventPublisher).publishEvent(PortOverviewChanged.panel("JUMPER_STATUS", 7L, "PANEL_001", List.of(1), 1718092800000L));
        verify(statusCommandTracker).complete(7L, MqttStatusCommandTracker.JUMPER_STATUS, null, "jmp_001");
    }

    private static Stream<Arguments> panelMessagesWithExtraFields() {
        return Stream.of(
            new String[]{"线架系统/CUST_001/dtu/DTU_001/register", "REGISTER", """
                {"firmware_version":"v1","network_type":"ethernet","panel_count":1,"uptime":1,
                 "panels":[{"panel_id":"PANEL_DTU_001_1","address":1,"position":1}]}
                """},
            new String[]{"线架系统/CUST_001/patchpanel/DTU_001/PANEL_DTU_001_1/status", "STATUS", """
                {"panel_id":"PANEL_DTU_001_1","address":1,"position":1,"online":true,"last_poll_time":1795489080700,
                 "ports":[{"port_id":1,"status":"CONNECTED","jumper_uid":"32E59506090104E0"}]}
                """},
            new String[]{"线架系统/CUST_001/jumper/DTU_001/status", "STATUS", """
                {"panels":[{"panel_id":"PANEL_DTU_001_1","position":1,
                 "ports":[{"port_id":1,"status":"CONNECTED","jumper_uid":"32E59506090104E0"}]}]}
                """}
        ).flatMap(message -> Stream.of(
            "\"510012001100004c30313356\"", "\"180040001400005959543056\"", "\"invalid\"", "null", "42", "{}", "[]"
        ).map(uid -> Arguments.of(message[0], message[1], message[2], uid)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"firmware_version", "network_type", "panel_count", "uptime", "panels", "panels.panel_id", "panels.address", "panels.position"})
    void extraFieldsDoNotAllowMissingRequiredRegisterFields(String field) throws Exception {
        ObjectNode root = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ObjectNode payload = (ObjectNode) root.get("payload");
        if (field.startsWith("panels.")) {
            ((ObjectNode) payload.get("panels").get(0)).remove(field.substring("panels.".length()));
        } else {
            payload.remove(field);
        }

        assertThatThrownBy(() -> processor.process("线架系统/default_customer/dtu/dtu_001/register", root.toString()))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining(field.substring(field.lastIndexOf('.') + 1));
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void acceptsExtraRegisteredPanelsForAddressDiagnosis() throws Exception {
        ObjectNode root = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ((ObjectNode) root.get("payload")).put("panel_count", 1);

        assertThat(processor.process("线架系统/default_customer/dtu/dtu_001/register", root.toString()))
            .containsEntry("kind","DTU_REGISTER");
        verify(jdbcTemplate,times(2)).update(contains("insert into dtu_panels"),any(Object[].class));
    }

    @Test
    void convertsAlarmToAlertAndSkipsDuplicateMessages() {
        String json = """
            {
              "msg_id":"alm_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"ALARM",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":8,
                "alarm_type":"ILLEGAL_DISCONNECT",
                "severity":"CRITICAL",
                "expected_jumper_uid":"32E59506090104E0",
                "actual_jumper_uid":null,
                "description":"端口8期望跳线，实际未读到"
              }
            }
            """;
        when(jdbcTemplate.update(any(String.class), any(Object[].class))).thenThrow(new DuplicateKeyException("duplicate"));

        Map<String, Object> result = processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/alarm", json);

        assertThat(result.get("duplicate")).isEqualTo(true);
    }

    @Test
    void acceptsLwtStatusWithoutMsgIdAndMarksDtuOffline() {
        String json = """
            {
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "online":false,
                "reason":"CONNECTION_LOST"
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/status", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate).update(contains("last_status_timestamp = coalesce"), eq("OFFLINE"), eq(false), eq("OFFLINE"), eq(false), eq(null), eq(false), eq(null), eq(false), eq(null), eq(false), eq(null), eq(false), eq(false), eq("CONNECTION_LOST"),
            eq(false), eq(null), eq(false), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null),
            eq(null), eq("DTU_001"), eq("CUST_001"), eq(null));
    }

    @Test
    void realDtuStatusHeartbeatRefreshesEvenWhenOffline() {
        // 7.4 dtu/{dtu_id}/status 即心跳通道：DTU 真实上报（带 timestamp）即使 network_status=offline，
        // 也应刷新 heartbeat_time；仅 LWT（无 timestamp）不刷新。
        String json = """
            {
              "msg_id":"status_offline_real",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "network_status":"offline",
                "panel_online":0,
                "panel_offline":4,
                "mqtt_connected":true,
                "rs485_status":"normal"
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/status", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        // heartbeat 标志（第 2 个参数）为 true：真实上报刷新最后心跳，尽管离线。
        // 使用 ArgumentCaptor 精确定位 dtu_controllers 的 update(String, Object[]) 重载。
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, org.mockito.Mockito.atLeastOnce()).update(sqlCaptor.capture(), argsCaptor.capture());
        // 找到 dtu_controllers 的 update（包含 heartbeat_time，不含 insert into mqtt_messages）
        Object[] statusArgs = null;
        for (int i = 0; i < sqlCaptor.getAllValues().size(); i++) {
            String sql = sqlCaptor.getAllValues().get(i);
            if (sql != null && sql.contains("update dtu_controllers") && sql.contains("heartbeat_time")) {
                statusArgs = argsCaptor.getAllValues().get(i);
                break;
            }
        }
        assertThat(statusArgs).as("dtu_controllers update args").isNotNull();
        // onlineStatus=OFFLINE 但 heartbeat 标志（第 2 参数）= true：真实上报刷新最后心跳
        assertThat(statusArgs[0]).isEqualTo("OFFLINE");
        assertThat(statusArgs[1]).isEqualTo(true);
    }

    @Test
    void skipsEnvironmentReadingWhenSensorUpdateTimeIsNullEvenWithMeasurements() {
        String json = """
            {
              "msg_id":"sen_without_time",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "temperature":28.5,
                "humidity":65.2,
                "sensor_update_time":null
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/env/DTU_001/sensor", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate, never()).update(contains("insert into dtu_env_readings"), any(Object[].class));
    }

    @Test
    void storesEnvironmentReadingWhenSensorUpdateTimeIsPresent() {
        String json = """
            {
              "msg_id":"sen_with_time",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "temperature":28.5,
                "humidity":null,
                "sensor_update_time":1718092700000
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/env/DTU_001/sensor", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate).update(
            contains("insert into dtu_env_readings"),
            eq(7L),
            eq(28.5),
            eq(null),
            eq(1718092700000L)
        );
    }

    @Test
    void rejectsEnvironmentReadingWithInvalidSensorUpdateTime() {
        String json = """
            {
              "msg_id":"sen_invalid_time",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "temperature":28.5,
                "humidity":65.2,
                "sensor_update_time":"invalid"
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/env/DTU_001/sensor", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("sensor_update_time");
    }

    @Test
    void acceptsBroadcastConfigResponseAndIgnoresUnknownOperation() {
        String json = """
            {
              "msg_id":"rsp_cfg_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"RESPONSE",
              "payload":{
                "original_msg_id":"cfg_001",
                "command":"BROADCAST_CONFIG",
                "success":true,
                "result":{"config_version":"2026061701"},
                "error_code":0,
                "error_message":null
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        assertThat(result.get("kind")).isEqualTo("DTU_RESPONSE");
    }

    @Test
    void responseWithForgedOriginalMessageIdOrWrongOwnershipCannotUpdateCommand() {
        String json = """
            {
              "msg_id":"rsp_forged_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"RESPONSE",
              "payload":{
                "original_msg_id":"forged_control_001",
                "command":"SET_PORT_LED",
                "success":true,
                "result":{"panel_id":"PANEL_001","port_id":5,"led_mode":"BLINK_RED"},
                "error_code":0,
                "error_message":null
              }
            }
            """;
        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("forged_control_001"), eq("CUST_001"), eq("DTU_001"), eq("SET_PORT_LED")
        )).thenReturn(List.of());

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        verify(jdbcTemplate, never()).update(contains("update commands"), any(Object[].class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void bindsMatchedControlResponseAndRecordsItsTerminalResult(boolean success) {
        int errorCode = success ? 0 : 1005;
        String errorMessage = success ? null : "MODBUS communication failed";
        String status = success ? "success" : "failed";
        String resultMessage = success ? "MQTT command success" : errorMessage;
        String json = """
            {
              "msg_id":"rsp_led_001","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
              "payload":{"original_msg_id":"led_001","command":"SET_PORT_LED","success":%s,
                "result":%s,"error_code":%d,"error_message":%s}
            }
            """.formatted(success, success ? "{}" : "null", errorCode, objectMapper.valueToTree(errorMessage));
        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("led_001"), eq("CUST_001"), eq("DTU_001"), eq("SET_PORT_LED")
        )).thenReturn(List.of(Map.of("id", 88L, "status", "running")));
        when(jdbcTemplate.update(contains("response_stage = ?"), any(Object[].class))).thenReturn(1);

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(
            sql.capture(), eq(status), eq(true), eq(false), eq("COMPLETED"), eq(true),
            eq(errorCode), eq(errorMessage), eq(resultMessage), eq(88L)
        );
        assertThat(sql.getValue().chars().filter(character -> character == '?').count()).isEqualTo(9L);
        verify(jdbcTemplate).update(
            "insert into command_logs(command_id, status, message) values (?, ?, ?)", 88L, status, resultMessage
        );
    }

    @Test
    void duplicateResponseOnlyWritesAuditLogAndDoesNotRewriteResult() {
        String json = """
            {
              "msg_id":"rsp_duplicate_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"RESPONSE",
              "payload":{
                "original_msg_id":"led_001",
                "command":"SET_PORT_LED",
                "success":true,
                "result":{"panel_id":"PANEL_001","port_id":5,"led_mode":"BLINK_RED"},
                "error_code":0,
                "error_message":null
              }
            }
            """;
        Map<String, Object> command = new java.util.HashMap<>();
        command.put("id", 88L);
        command.put("status", "success");
        command.put("responded_at", java.time.Instant.now());
        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("led_001"), eq("CUST_001"), eq("DTU_001"), eq("SET_PORT_LED")
        )).thenReturn(List.of(command));

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        verify(jdbcTemplate).update(
            "insert into command_logs(command_id, status, message) values (?, 'duplicate_response', ?)",
            88L,
            "Ignored duplicate MQTT response msg_id=rsp_duplicate_001"
        );
        verify(jdbcTemplate, never()).update(contains("set status = ?"), any(Object[].class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"status\":\"UNKNOWN\",\"jumper_uid\":null}",
        "{\"status\":\"CONNECTED\",\"jumper_uid\":null}",
        "{\"status\":\"DISCONNECTED\"}",
        "{\"status\":\"CONNECTED\",\"jumper_uid\":\"0000000000000000\"}",
        "{\"status\":\"CONNECTED\",\"jumper_uid\":1234567890123456}",
        "{\"status\":\"ILLEGAL\",\"jumper_uid\":\"bad\"}",
        "{\"status\":\"INVALID\",\"jumper_uid\":null}"
    })
    void unresolvedReadNeverSuppliesCurrentUid(String json) throws Exception {
        var reading = MqttProtocolValidator.portSnapshot(objectMapper.readTree(json), false);
        assertThat(reading.physicalStatus()).isEqualTo("UNKNOWN");
        assertThat(reading.uid()).isNull();
    }

    @Test
    void illegalSnapshotWithoutUidIsATrustedEmptySample() throws Exception {
        var reading = MqttProtocolValidator.portSnapshot(
            objectMapper.readTree("{\"status\":\"ILLEGAL\",\"jumper_uid\":null}"), false);

        assertThat(reading.rawStatus()).isEqualTo("ILLEGAL");
        assertThat(reading.physicalStatus()).isEqualTo("DISCONNECTED");
        assertThat(reading.uid()).isNull();
        assertThat(reading.issue()).isNull();
        assertThat(reading.known()).isTrue();
    }

    @Test
    void illegalSnapshotWithUidIsAnIllegalInsertThatKeepsTheCard() throws Exception {
        var reading = MqttProtocolValidator.portSnapshot(
            objectMapper.readTree("{\"status\":\"ILLEGAL\",\"jumper_uid\":\"65C3839B75215301\"}"), false);

        assertThat(reading.rawStatus()).isEqualTo("ILLEGAL");
        assertThat(reading.physicalStatus()).isEqualTo("CONNECTED");
        assertThat(reading.uid()).isEqualTo("65C3839B75215301");
        assertThat(reading.issue()).isNull();
        assertThat(reading.known()).isTrue();
    }

    @Test
    void acceptsCellularNetworkTypeInRegister() throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ((ObjectNode) register.get("payload")).put("network_type", "cellular");

        processor.process("线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register));

        verify(jdbcTemplate).update(contains("record_source = 'MQTT'"), eq("dtu_001"), eq("default_customer"), eq("dtu_001"),
            eq("v1.0.2"), eq("v1.0"), eq(2), eq("cellular"), eq(null), eq(979534L), eq("MQTT"), eq(null), eq(null), eq(1795489080799L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ethernet", "wifi", "4g", "5g"})
    void keepsNetworkTypesOfOlderFirmwareAccepted(String networkType) throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ((ObjectNode) register.get("payload")).put("network_type", networkType);

        Map<String, Object> result = processor.process(
            "线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register));

        assertThat(result).containsEntry("kind", "DTU_REGISTER");
    }

    @Test
    void rejectsNetworkTypeOutsideProtocol() throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ((ObjectNode) register.get("payload")).put("network_type", "lora");

        assertThatThrownBy(() -> processor.process(
            "线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register)))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("network_type");
    }

    @Test
    void acceptsCustomPanelIdAndModbusRangeAddress() throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ObjectNode payload = (ObjectNode) register.get("payload");
        payload.put("panel_count", 1);
        payload.putArray("panels").addObject().put("panel_id", "RACK-A-P01").put("address", 247).put("position", 1);

        processor.process("线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register));

        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq(null), eq("RACK-A-P01"), eq("7:247"),
            eq(247), eq(1), eq(true), eq(null), eq(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A/B", "A+B", "A#B", " A", "A B"})
    void rejectsPanelIdThatCannotTravelAsOneTopicLevel(String panelId) throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ObjectNode payload = (ObjectNode) register.get("payload");
        payload.put("panel_count", 1);
        payload.putArray("panels").addObject().put("panel_id", panelId).put("address", 1).put("position", 1);

        assertThatThrownBy(() -> processor.process(
            "线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register)))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("panel_id");
    }

    @Test
    void rejectsAddressAboveModbusRange() throws Exception {
        ObjectNode register = (ObjectNode) objectMapper.readTree(FIELD_REGISTER);
        ObjectNode payload = (ObjectNode) register.get("payload");
        payload.put("panel_count", 1);
        payload.putArray("panels").addObject().put("panel_id", "PANEL_dtu_001_248").put("address", 248).put("position", 1);

        assertThatThrownBy(() -> processor.process(
            "线架系统/default_customer/dtu/dtu_001/register", objectMapper.writeValueAsString(register)))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("address");
    }

    @Test
    void acceptsHardwareDeliveryFailureWithEmptyResultAndErrorCode1008() {
        String message = "卡号下发硬件失败: timeout";
        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("sync_001"), eq("CUST_001"), eq("DTU_001"), eq("SYNC_PORT_MAPPING")
        )).thenReturn(List.of(Map.of("id", 89L, "status", "running")));
        when(jdbcTemplate.update(contains("response_stage = ?"), any(Object[].class))).thenReturn(1);

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", """
            {"msg_id":"rsp_sync_1008","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"sync_001","command":"SYNC_PORT_MAPPING","success":false,
               "result":{},"error_code":1008,"error_message":"%s"}}
            """.formatted(message));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(sql.capture(), eq("failed"), eq(true), eq(false), eq("COMPLETED"), eq(true),
            eq(1008), eq(message), eq(message), eq(89L));
        assertThat(sql.getValue().chars().filter(character -> character == '?').count()).isEqualTo(9L);
    }

    @Test
    void acceptsFailedReplyThatLeavesErrorCodeUnset() {
        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("led_001"), eq("CUST_001"), eq("DTU_001"), eq("SET_PORT_LED")
        )).thenReturn(List.of(Map.of("id", 88L, "status", "running")));
        when(jdbcTemplate.update(contains("response_stage = ?"), any(Object[].class))).thenReturn(1);

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", """
            {"msg_id":"rsp_failed_nocode","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"led_001","command":"SET_PORT_LED","success":false,
               "result":null,"error_message":"MODBUS read failed"}}
            """);

        verify(jdbcTemplate).update(contains("response_stage = ?"), eq("failed"), eq(true), eq(false), eq("COMPLETED"), eq(true),
            eq(null), eq("MODBUS read failed"), eq("MODBUS read failed"), eq(88L));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"command\":\"SET_PORT_LED\",\"success\":true,\"result\":{},\"error_code\":1005,\"error_message\":null}",
        "{\"command\":\"SET_PORT_LED\",\"success\":true,\"result\":{},\"error_code\":1011,\"error_message\":null}",
        "{\"command\":\"SET_PORT_LED\",\"success\":false,\"result\":null,\"error_code\":1010,\"error_message\":\"x\"}",
        "{\"command\":\"SET_PORT_LED\",\"success\":false,\"result\":null,\"error_code\":1005,\"error_message\":null}"
    })
    void rejectsResponseOutcomeOutsideProtocol(String payload) {
        String json = """
            {"msg_id":"rsp_bad_outcome","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"led_001",%s}}
            """.formatted(payload.substring(1));

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/dtu/DTU_001/response", json))
            .isInstanceOf(MqttProtocolException.class);
        verify(jdbcTemplate, never()).update(contains("insert into mqtt_messages"), any(Object[].class));
    }

    @Test
    void acceptsIdempotentBroadcastConfigSkipWithErrorCode1011() {
        when(jdbcTemplate.queryForList(
            contains("from mqtt_broadcast_operations"), eq("cfg_001")
        )).thenReturn(List.of(Map.of("id", 5L, "status", "PUBLISHED", "customer_id", "CUST_001", "expected_count", 2, "response_count", 0)));

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/response", """
            {"msg_id":"rsp_cfg_skip","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"cfg_001","command":"BROADCAST_CONFIG","success":true,
               "result":{"applied_version":"2026122401","applied_items":[],"restart_required":false},
               "error_code":1011,"error_message":null}}
            """);

        assertThat(result).containsEntry("kind", "DTU_RESPONSE");
        verify(jdbcTemplate).update(contains("insert into mqtt_broadcast_responses"), eq(5L), eq("CUST_001"), eq("DTU_001"),
            eq("rsp_cfg_skip"), eq(true), eq(1011), eq(null), any(String.class));
    }

    @Test
    void acceptsReadPanelStatusReplyOnPanelStatusTopicAsEvidenceOnly() {
        when(jdbcTemplate.queryForList(
            contains("command_type = 'READ_PANEL_STATUS'"), eq("read_001"), eq("CUST_001"), eq("DTU_001")
        )).thenReturn(List.of(Map.of("id", 90L, "status", "running")));
        String json = """
            {"msg_id":"rsp_read_001","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"read_001","command":"READ_PANEL_STATUS","success":true,
               "result":{"device_address":1,"run_status":0,"led_control":0,
                 "antenna_status":[0,0,1,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0],"raw_registers":[0,0]},
               "error_code":0,"error_message":null}}
            """;

        processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status", json);

        verify(jdbcTemplate).update(contains("insert into mqtt_messages"),
            eq("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status"), eq("rsp_read_001"), eq("CUST_001"), eq("DTU_001"),
            eq("RESPONSE"), eq(json));
        verify(jdbcTemplate).update("insert into command_logs(command_id, status, message) values (?, ?, ?)",
            90L, "running", "收到 READ_PANEL_STATUS 回包（面板 PANEL_001）：读取成功，有卡端口 1/24");
        verify(jdbcTemplate, never()).update(contains("insert into dtu_port_states"), any(Object[].class));
        verify(jdbcTemplate, never()).update(contains("insert into dtu_panels"), any(Object[].class));
        verify(statusCommandTracker, never()).complete(any(), any(), any(), any());
    }

    @Test
    void acceptsFailedReadPanelStatusReplyWithoutErrorCode() {
        when(jdbcTemplate.queryForList(
            contains("command_type = 'READ_PANEL_STATUS'"), eq("read_002"), eq("CUST_001"), eq("DTU_001")
        )).thenReturn(List.of(Map.of("id", 91L, "status", "running")));

        processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status", """
            {"msg_id":"rsp_read_fail","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"read_002","command":"READ_PANEL_STATUS","success":false,
               "result":null,"error_message":"MODBUS read timeout"}}
            """);

        verify(jdbcTemplate).update("insert into command_logs(command_id, status, message) values (?, ?, ?)",
            91L, "running", "收到 READ_PANEL_STATUS 回包（面板 PANEL_001）：读取失败：MODBUS read timeout");
    }

    @Test
    void rejectsResponseCommandsOtherThanReadPanelStatusOnPanelStatusTopic() {
        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status", """
            {"msg_id":"rsp_led_wrong_topic","timestamp":1718092800000,"dtu_id":"DTU_001","type":"RESPONSE",
             "payload":{"original_msg_id":"led_001","command":"SET_PORT_LED","success":true,"result":{},"error_code":0,"error_message":null}}
            """)).isInstanceOf(MqttProtocolException.class).hasMessageContaining("panel status topic");
    }

    @Test
    void mappingCommandsAcceptTwelveOrSixteenDigitUids() throws Exception {
        ObjectNode params = (ObjectNode) objectMapper.readTree("{\"port_id\":5,\"jumper_uid\":\"A145751F5301\"}");
        MqttProtocolValidator.validateCommand("SYNC_PORT_MAPPING", "PANEL_001", params);

        params.put("jumper_uid", "65C3A145751F5301");
        MqttProtocolValidator.validateCommand("SYNC_PORT_MAPPING", "PANEL_001", params);

        params.put("jumper_uid", "65C3A145751F53");
        assertThatThrownBy(() -> MqttProtocolValidator.validateCommand("SYNC_PORT_MAPPING", "PANEL_001", params))
            .isInstanceOf(MqttProtocolException.class).hasMessageContaining("jumper_uid");
    }

    @Test
    void directedConfigCommandIsNoLongerPublishable() {
        ObjectNode params = objectMapper.createObjectNode().put("config_version", "2026122401");
        params.set("items", objectMapper.createObjectNode());

        assertThatThrownBy(() -> MqttProtocolValidator.validateCommand("APPLY_DTU_CONFIG", "dtu", params))
            .isInstanceOf(MqttProtocolException.class).hasMessageContaining("Unsupported MQTT command");
    }

    @Test
    void otaUpgradeAcceptsSha1Checksum() {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("firmware_url", "https://ota.example.com/firmware.tar.gz");
        params.put("firmware_version", "v1.0.4");
        params.put("file_size", 1048576);
        params.put("checksum", "a".repeat(40));
        params.put("checksum_type", "SHA1");

        MqttProtocolValidator.validateCommand("OTA_UPGRADE", "dtu", params);
    }

    @Test
    void jumperSnapshotSkipsInvalidIdsAndQuarantinesDuplicates() {
        processor.process("线架系统/CUST_001/jumper/DTU_001/status", """
            {"msg_id":"jmp_mixed","timestamp":1718092800000,"dtu_id":"DTU_001","type":"STATUS",
             "payload":{"panels":[{"panel_id":"PANEL_001","position":1,"ports":[
             null,{"port_id":1.2},{"port_id":25},{"port_id":"2"},
             {"port_id":7,"status":"DISCONNECTED","jumper_uid":null},
             {"port_id":7,"status":"CONNECTED","jumper_uid":"65C3A145751F5301"},
             {"port_id":9,"status":"ILLEGAL","jumper_uid":"65C3A145751F5301"}]}]}}
            """);
        verify(jdbcTemplate, times(2)).update(contains("insert into dtu_port_states"), any(Object[].class));
        verify(jdbcTemplate).update(contains("insert into dtu_port_states"), eq(7L), eq("PANEL_001"),
            eq(7), eq("UNKNOWN"), eq(null), eq(null), eq(null), eq("UNKNOWN"), eq("UNKNOWN"),
            eq(1718092800000L), eq(1718092800000L));
    }

    @Test
    void isolatesInvalidSnapshotButStillRejectsInvalidAlarm() {
        processor.process(
            "线架系统/CUST_001/patchpanel/DTU_001/PANEL_DTU_001_1/status",
            """
                {"msg_id":"status_bad_combo","timestamp":1718092800000,"dtu_id":"DTU_001","type":"STATUS","payload":{"panel_id":"PANEL_DTU_001_1","address":1,"position":1,"online":true,"last_poll_time":1718092800000,"ports":[{"port_id":1,"status":"DISCONNECTED","jumper_uid":"32E59506090104E0"}]}}
                """
        );
        verify(jdbcTemplate).update(contains("insert into dtu_port_states"), eq(7L), eq("PANEL_DTU_001_1"),
            eq(1), eq("UNKNOWN"), eq(null), eq(null), eq(null), eq("DISCONNECTED"), eq("UNKNOWN"),
            eq(1718092800000L), eq(1718092800000L));

        assertThatThrownBy(() -> processor.process(
            "线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/alarm",
            """
                {"msg_id":"alarm_bad_combo","timestamp":1718092800000,"dtu_id":"DTU_001","type":"ALARM","payload":{"panel_id":"PANEL_001","port_id":1,"alarm_type":"ILLEGAL_CONNECT","severity":"WARNING","expected_jumper_uid":"32E59506090104E0","actual_jumper_uid":"32E59506090104E0"}}
                """
        )).isInstanceOf(MqttProtocolException.class).hasMessageContaining("different");
    }

    @Test
    void alarmUsesOnlyMatchingAppliedMappingAndBindsTheConcretePanelPort() {
        String json = """
            {
              "msg_id":"alm_applied_001","timestamp":1718092800000,"dtu_id":"DTU_001","type":"ALARM",
              "payload":{"panel_id":"PANEL_001","port_id":8,"alarm_type":"ILLEGAL_DISCONNECT","severity":"CRITICAL",
                "expected_jumper_uid":"32E59506090104E0","actual_jumper_uid":null}
            }
            """;
        when(jdbcTemplate.queryForList(contains("applied_mapping_version"), any(Object[].class)))
            .thenReturn(List.of(Map.of("matches", true)));
        when(jdbcTemplate.queryForObject(
            eq("select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?"),
            eq(Long.class), eq(7L), eq("PANEL_001"), eq(8)
        )).thenReturn(48L);

        processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/alarm", json);

        verify(alertService).createAlert(
            eq("ILLEGAL_DISCONNECT"), eq("critical"), eq("PATCH_PANEL_PORT"), eq(48L),
            eq("配线架端口非法跳线告警"), eq(null),
            eq("CUST_001:DTU_001:PANEL_001:8:ILLEGAL_DISCONNECT"), any(Map.class)
        );
    }

    @Test
    void rejectsCpuOrMemoryUsageOutsideProtocolRange() {
        assertThatThrownBy(() -> processor.process(
            "线架系统/CUST_001/dtu/DTU_001/status",
            """
                {"msg_id":"status_invalid_cpu","timestamp":1718092800000,"dtu_id":"DTU_001","type":"STATUS","payload":{"cpu_usage":101,"memory_usage":42,"network_status":"online","panel_online":0,"panel_offline":0,"mqtt_connected":true,"rs485_status":"normal"}}
                """
        )).isInstanceOf(MqttProtocolException.class).hasMessageContaining("cpu_usage");
    }

    @Test
    void rejectsControlTopicAsInboundMessage() {
        String json = """
            {
              "msg_id":"ctrl_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"CONTROL",
              "payload":{
                "command":"QUERY_DTU_STATUS",
                "target":"dtu",
                "params":{}
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/dtu/DTU_001/control", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("control");
    }

    @Test
    void acceptsOtaProgressStatusPayload() {
        String json = """
            {
              "msg_id":"ota_status_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "ota_status":"DOWNLOADING",
                "ota_progress":45,
                "firmware_version":"v1.2.4"
              }
            }
            """;

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/status", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate).update(contains("last_status_timestamp"), eq("ONLINE"), eq(true), eq("ONLINE"), eq(true), eq(null), eq(true), eq(null), eq(true), eq(null), eq(true), eq(null), eq(true), eq(true), eq(null),
            eq(true), eq(null), eq(true), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null),
            eq(1718092800000L), eq("DTU_001"), eq("CUST_001"), eq(1718092800000L));
    }

    @Test
    void keepsSuccessfulOtaResponseRunningUntilRegisterConfirmsVersion() {
        String json = """
            {
              "msg_id":"rsp_ota_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"RESPONSE",
              "payload":{
                "original_msg_id":"ota_001",
                "command":"OTA_UPGRADE",
                "success":true,
                "result":{
                  "firmware_version":"v1.2.4",
                  "ota_status":"DOWNLOADING",
                  "restart_required":false
                },
                "error_code":0,
                "error_message":null
              }
            }
            """;

        when(jdbcTemplate.queryForList(
            contains("from commands"), eq("ota_001"), eq("CUST_001"), eq("DTU_001"), eq("OTA_UPGRADE")
        )).thenReturn(List.of(Map.of("id", 71L, "status", "running", "response_stage", "PUBLISHED")));
        when(jdbcTemplate.update(contains("where id = ?"), any(Object[].class))).thenReturn(1);

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        verify(jdbcTemplate).update(contains("response_stage = ?"), eq("running"), eq(false), eq(true), eq("ACCEPTED"), eq(false), eq(0), eq(null), eq("OTA 已接受，正在处理"), eq(71L));
    }

    @Test
    void confirmsLatestOtaCommandOnlyAfterRegisterReportsTargetVersion() {
        String json = """
            {
              "msg_id":"reg_ota_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"REGISTER",
              "payload":{
                "firmware_version":"v1.2.4",
                "hardware_version":"v2.0",
                "panel_count":0,
                "network_type":"ethernet",
                "signal_strength":null,
                "uptime":1000,
                "panels":[]
              }
            }
            """;
        when(jdbcTemplate.queryForList(contains("from commands"), eq(7L), eq("v1.2.4")))
            .thenReturn(List.of(Map.of("id", 99L)));
        when(jdbcTemplate.update(
            contains("update commands"),
            eq("OTA confirmed by REGISTER firmware_version=v1.2.4"),
            eq(99L)
        )).thenReturn(1);

        processor.process("线架系统/CUST_001/dtu/DTU_001/register", json);

        verify(jdbcTemplate).update(
            contains("update commands"),
            eq("OTA confirmed by REGISTER firmware_version=v1.2.4"),
            eq(99L)
        );
        verify(jdbcTemplate).update(
            "insert into command_logs(command_id, status, message) values (?, 'success', ?)",
            99L,
            "OTA confirmed by REGISTER firmware_version=v1.2.4"
        );
    }

    @Test
    void storesDtuStatusMetricsForOperationsMonitor() {
        String json = """
            {
              "msg_id":"hbt_metric_001",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "cpu_usage":35,
                "memory_usage":42,
                "temperature":45.5,
                "network_status":"online",
                "panel_online":3,
                "panel_offline":0,
                "screen_connected":false,
                "mqtt_connected":true,
                "rs485_status":"normal"
              }
            }
            """;
        when(jdbcTemplate.queryForObject("select id from dtu_controllers where customer_id = ? and code = ?", Long.class, "CUST_001", "DTU_001")).thenReturn(7L);

        Map<String, Object> result = processor.process("线架系统/CUST_001/dtu/DTU_001/status", json);

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate).update(contains("insert into dtu_status_metric_readings"), eq(7L), eq("CUST_001"), eq(35.0), eq(42.0), eq(45.5), eq("online"), eq(true), eq("normal"), eq(3), eq(0), eq("hbt_metric_001"), eq(1718092800000L));
    }

    @Test
    void rejectsEnvelopeTypeThatDoesNotMatchTopic() {
        String json = """
            {
              "msg_id":"evt_bad_type",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":5,
                "event_type":"CONNECT",
                "event_id":"evt_bad_type",
                "jumper_uid":"32E59506090104E0",
                "previous_jumper_uid":null
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("type");
    }

    @Test
    void rejectsPatchPanelPayloadThatDoesNotMatchTopicPanelId() {
        String json = """
            {
              "msg_id":"evt_wrong_panel",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"EVENT",
              "payload":{
                "panel_id":"PANEL_002",
                "port_id":5,
                "event_type":"CONNECT",
                "event_id":"evt_wrong_panel",
                "jumper_uid":"32E59506090104E0",
                "previous_jumper_uid":null
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("panel_id");
    }

    @Test
    void rejectsInvalidPanelEventType() {
        String json = """
            {
              "msg_id":"evt_bad_event",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"EVENT",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":5,
                "event_type":"NONE",
                "event_id":"evt_bad_event",
                "jumper_uid":null,
                "previous_jumper_uid":null
              }
            }
            """;
        when(jdbcTemplate.queryForObject("select id from dtu_controllers where customer_id = ? and code = ?", Long.class, "CUST_001", "DTU_001")).thenReturn(7L);

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("event_type");
    }

    @Test
    void rejectsUnknownLiteralAsJumperUid() {
        String json = """
            {
              "msg_id":"pst_bad_uid",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"STATUS",
              "payload":{
                "panel_id":"PANEL_DTU_001_1",
                "position":1,
                "address":1,
                "online":true,
                "last_poll_time":1718092795000,
                "ports":[
                  {"port_id":1,"status":"UNKNOWN","jumper_uid":"UNKNOWN"}
                ]
              }
            }
            """;
        when(jdbcTemplate.queryForObject("select id from dtu_controllers where customer_id = ? and code = ?", Long.class, "CUST_001", "DTU_001")).thenReturn(7L);

        processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_DTU_001_1/status", json);
        verify(jdbcTemplate).update(contains("insert into dtu_port_states"), eq(7L), eq("PANEL_DTU_001_1"),
            eq(1), eq("UNKNOWN"), eq(null), eq(null), eq(null), eq("UNKNOWN"), eq("UNKNOWN"),
            eq(1718092795000L), eq(1718092795000L));
    }

    @Test
    void rejectsConnectEventWithoutJumperUid() {
        String json = """
            {
              "msg_id":"evt_missing_uid",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"EVENT",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":5,
                "event_type":"CONNECT",
                "event_id":"evt_missing_uid",
                "jumper_uid":null,
                "previous_jumper_uid":null
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("CONNECT");
    }

    @Test
    void rejectsAlarmWithoutExpectedJumperUid() {
        String json = """
            {
              "msg_id":"alm_missing_expected",
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"ALARM",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":8,
                "alarm_type":"ILLEGAL_DISCONNECT",
                "severity":"WARNING",
                "expected_jumper_uid":null,
                "actual_jumper_uid":null
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/alarm", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("expected_jumper_uid");
    }

    @Test
    void rejectsMissingMsgIdOutsideLwtStatus() {
        String json = """
            {
              "timestamp":1718092800000,
              "dtu_id":"DTU_001",
              "type":"EVENT",
              "payload":{
                "panel_id":"PANEL_001",
                "port_id":5,
                "event_type":"CONNECT",
                "event_id":"evt_missing_msg",
                "jumper_uid":"32E59506090104E0",
                "previous_jumper_uid":null
              }
            }
            """;

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("msg_id");
    }

    @Test
    void rejectsInboundCustomerOutsideActiveMqttConfiguration() {
        when(configService.isCustomerAllowed("TENANT_B")).thenReturn(false);

        assertThatThrownBy(() -> processor.process(
            "线架系统/TENANT_B/dtu/DTU_001/register",
            """
                {
                  "msg_id":"reg_wrong_tenant",
                  "timestamp":1718092800000,
                  "dtu_id":"DTU_001",
                  "type":"REGISTER",
                  "payload":{"firmware_version":"v1","network_type":"ethernet","panel_count":0,"uptime":1,"panels":[]}
                }
                """
        ))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("customer_id");
    }

    @Test
    void rejectsDtuIdCaseMismatchBetweenTopicAndPayload() {
        assertThatThrownBy(() -> processor.process(
            "线架系统/CUST_001/dtu/dtu_001/register",
            """
                {
                  "msg_id":"reg_case_mismatch",
                  "timestamp":1718092800000,
                  "dtu_id":"DTU_001",
                  "type":"REGISTER",
                  "payload":{"firmware_version":"v1","network_type":"ethernet","panel_count":0,"uptime":1,"panels":[]}
                }
                """
        ))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("case-sensitive");
    }

    @Test
    void reportsUnknownDtuBeforeWritingStatusBusinessMessage() {
        when(jdbcTemplate.queryForObject(
            "select id from dtu_controllers where customer_id = ? and code = ?",
            Long.class,
            "CUST_001",
            "DTU_UNKNOWN"
        )).thenReturn(null);

        assertThatThrownBy(() -> processor.process(
            "线架系统/CUST_001/dtu/DTU_UNKNOWN/status",
            """
                {
                  "msg_id":"status_unknown",
                  "timestamp":1718092800000,
                  "dtu_id":"DTU_UNKNOWN",
                  "type":"STATUS",
                  "payload":{
                    "online":true,
                    "network_status":"online",
                    "panel_online":0,
                    "panel_offline":0,
                    "mqtt_connected":true,
                    "rs485_status":"normal",
                    "cpu_usage":20
                  }
                }
                """
        ))
            .isInstanceOf(UnknownDtuException.class)
            .hasMessageContaining("DTU_UNKNOWN");
    }
}
