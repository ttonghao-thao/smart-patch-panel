package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.phase2.AlertService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttMessageProcessorTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final AlertService alertService = org.mockito.Mockito.mock(AlertService.class);
    private final MqttClientConfigService configService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final MqttDiscoveryTracker discoveryTracker = org.mockito.Mockito.mock(MqttDiscoveryTracker.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MqttMessageProcessor processor = new MqttMessageProcessor(
        jdbcTemplate,
        alertService,
        objectMapper,
        new MqttTopicRouter("线架系统"),
        configService,
        discoveryTracker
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
                  {"panel_id":"PANEL_001","address":1,"position":1},
                  {"panel_id":"PANEL_002","address":2,"position":2}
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
        verify(jdbcTemplate).update(eq("""
            insert into dtu_controllers(code, customer_id, name, firmware_version, hardware_version, panel_count, network_type, signal_strength, uptime_ms, record_source, discovery_request_id, discovered_at, online_status, alarm_status, mqtt_connected, last_register_at, heartbeat_time, updated_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, case when ?::varchar is null then null else now() end, 'ONLINE', 'NORMAL', true, now(), now(), now())
            on conflict (customer_id, code) do update set
                firmware_version = excluded.firmware_version,
                hardware_version = excluded.hardware_version,
                panel_count = excluded.panel_count,
                network_type = excluded.network_type,
                signal_strength = excluded.signal_strength,
                uptime_ms = excluded.uptime_ms,
                record_source = case
                    when excluded.record_source = 'DISCOVERED' then 'DISCOVERED'
                    else dtu_controllers.record_source
                end,
                discovery_request_id = coalesce(excluded.discovery_request_id, dtu_controllers.discovery_request_id),
                discovered_at = case
                    when excluded.record_source = 'DISCOVERED' then coalesce(dtu_controllers.discovered_at, now())
                    else dtu_controllers.discovered_at
                end,
                online_status = 'ONLINE',
                alarm_status = 'NORMAL',
                mqtt_connected = true,
                last_register_at = now(),
                heartbeat_time = now(),
                updated_at = now()
            """), eq("DTU_001"), eq("CUST_001"), eq("DTU_001"), eq("v1.2.3"), eq("v2.0"), eq(2), eq("ethernet"), eq(null), eq(3600000L), eq("DISCOVERED"), eq("discover_001"), eq("discover_001"));
        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq("PANEL_001"), eq(1), eq(1), eq(true), eq(null), eq(null));
        verify(jdbcTemplate).update(contains("insert into dtu_panels"), eq(7L), eq("PANEL_002"), eq(2), eq(2), eq(true), eq(null), eq(null));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), eq(null), eq(7L), eq(null), eq("PANEL_001"), eq(null), eq(1), eq(1), eq(true), eq(null), eq(null), eq("ONLINE"));
        verify(jdbcTemplate).update(contains("insert into nms_dtu_rs485_nodes"), eq(null), eq(7L), eq(null), eq("PANEL_002"), eq(null), eq(2), eq(2), eq(true), eq(null), eq(null), eq("ONLINE"));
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
        verify(jdbcTemplate).update(eq("""
            update dtu_controllers
            set online_status = coalesce(?::varchar, online_status),
                heartbeat_time = now(),
                mqtt_connected = coalesce(?::boolean, mqtt_connected),
                rs485_status = coalesce(?::varchar, rs485_status),
                panel_online = coalesce(?::integer, panel_online),
                panel_offline = coalesce(?::integer, panel_offline),
                updated_at = now()
            where code = ?
              and customer_id = ?
            """), eq("OFFLINE"), eq(false), eq(null), eq(null), eq(null), eq("DTU_001"), eq("CUST_001"));
    }

    @Test
    void acceptsBroadcastConfigResponseCommand() {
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

        assertThat(result.get("duplicate")).isEqualTo(false);
        verify(jdbcTemplate).update(eq("""
            update commands
            set status = ?,
                responded_at = now(),
                finished_at = case when ? then now() else finished_at end,
                error_code = ?,
                error_message = ?,
                result_message = ?,
                updated_at = now()
            where mqtt_msg_id = ?
            """), eq("success"), eq(true), eq(0), eq(null), eq("MQTT command success"), eq("cfg_001"));
        verify(jdbcTemplate).update("insert into command_logs(command_id, status, message) select id, ?, ? from commands where mqtt_msg_id = ?", "success", "MQTT command success", "cfg_001");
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
        verify(jdbcTemplate).update(eq("""
            update dtu_controllers
            set online_status = coalesce(?::varchar, online_status),
                heartbeat_time = now(),
                mqtt_connected = coalesce(?::boolean, mqtt_connected),
                rs485_status = coalesce(?::varchar, rs485_status),
                panel_online = coalesce(?::integer, panel_online),
                panel_offline = coalesce(?::integer, panel_offline),
                updated_at = now()
            where code = ?
              and customer_id = ?
            """), eq("ONLINE"), eq(true), eq(null), eq(null), eq(null), eq("DTU_001"), eq("CUST_001"));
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

        processor.process("线架系统/CUST_001/dtu/DTU_001/response", json);

        verify(jdbcTemplate).update(eq("""
            update commands
            set status = ?,
                responded_at = now(),
                finished_at = case when ? then now() else finished_at end,
                error_code = ?,
                error_message = ?,
                result_message = ?,
                updated_at = now()
            where mqtt_msg_id = ?
            """), eq("running"), eq(false), eq(0), eq(null),
            eq("OTA response received; awaiting REGISTER firmware confirmation"), eq("ota_001"));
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
                "panel_id":"PANEL_001",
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

        assertThatThrownBy(() -> processor.process("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status", json))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("jumper_uid");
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
