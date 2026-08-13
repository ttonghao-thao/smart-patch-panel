package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class CommandMqttServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final RecordingGateway gateway = new RecordingGateway();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MqttProperties properties = new MqttProperties();
    private final MqttClientConfigService configService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final CommandMqttService service = new CommandMqttService(jdbcTemplate, gateway, objectMapper, configService);

    CommandMqttServiceTest() {
        when(configService.current()).thenAnswer(invocation -> MqttClientConfigService.fromProperties(properties));
    }

    @Test
    void publishesControlEnvelopeAndMarksCommandRunning() throws Exception {
        properties.setRootTopic("线架系统");
        properties.setDefaultCustomerId("CUST_001");
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 9L)).thenReturn(Map.of(
            "id", 9L,
            "command_no", "CMD-001",
            "command_type", "SET_PORT_LED",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{\"target\":\"PANEL_001\",\"params\":{\"port_id\":5,\"led_mode\":\"BLINK_RED\"}}"
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        Map<String, Object> result = service.publishCommand(9L);

        assertThat(gateway.topic).isEqualTo("线架系统/CUST_001/dtu/DTU_001/control");
        assertThat(gateway.qos).isEqualTo(1);
        assertThat(gateway.retained).isFalse();
        JsonNode envelope = objectMapper.readTree(gateway.payload);
        assertThat(envelope.get("msg_id").asText()).isEqualTo("CMD-001");
        assertThat(envelope.get("dtu_id").asText()).isEqualTo("DTU_001");
        assertThat(envelope.get("type").asText()).isEqualTo("CONTROL");
        assertThat(envelope.at("/payload/command").asText()).isEqualTo("SET_PORT_LED");
        assertThat(envelope.at("/payload/target").asText()).isEqualTo("PANEL_001");
        assertThat(envelope.at("/payload/params/port_id").asInt()).isEqualTo(5);
        assertThat(result.get("mqttTopic")).isEqualTo("线架系统/CUST_001/dtu/DTU_001/control");

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(eq("""
            update commands
            set status = 'running',
                mqtt_msg_id = ?,
                customer_id = ?,
                dtu_code = ?,
                target_panel_id = ?,
                published_at = now(),
                response_stage = 'PUBLISHED',
                deadline_at = now() + (? * interval '1 second'),
                result_message = 'MQTT command published',
                updated_at = now()
            where id = ?
            """), args.capture());
        assertThat(args.getValue()).containsExactly("CMD-001", "CUST_001", "DTU_001", "PANEL_001", 60, 9L);
        verify(jdbcTemplate).update("insert into command_logs(command_id, status, message) values (?, 'running', ?)", 9L, "MQTT command published to 线架系统/CUST_001/dtu/DTU_001/control");
    }

    @Test
    void rejectsInvalidLedModeBeforePublishing() {
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 10L)).thenReturn(Map.of(
            "id", 10L,
            "command_no", "CMD-002",
            "command_type", "SET_PORT_LED",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{\"target\":\"PANEL_001\",\"params\":{\"port_id\":5,\"led_mode\":\"RED\"}}"
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        assertThatThrownBy(() -> service.publishCommand(10L))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("led_mode");
    }

    @Test
    void rejectsDirectedCommandWhenNeitherPayloadNorConfigHasCustomerId() {
        properties.setDefaultCustomerId("");
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 14L)).thenReturn(Map.of(
            "id", 14L,
            "command_no", "CMD-006",
            "command_type", "QUERY_DTU_STATUS",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{}"
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        assertThatThrownBy(() -> service.publishCommand(14L))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("customer_id");
    }

    @Test
    void rejectsSyncPortMappingWithoutJumperUidField() {
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 11L)).thenReturn(Map.of(
            "id", 11L,
            "command_no", "CMD-003",
            "command_type", "SYNC_PORT_MAPPING",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{\"target\":\"PANEL_001\",\"params\":{\"port_id\":5}}"
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        assertThatThrownBy(() -> service.publishCommand(11L))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("jumper_uid");
    }

    @Test
    void rejectsOtaUpgradeWithoutFirmwareMetadata() {
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 12L)).thenReturn(Map.of(
            "id", 12L,
            "command_no", "CMD-004",
            "command_type", "OTA_UPGRADE",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{\"target\":\"dtu\",\"params\":{\"firmware_url\":\"https://ota.example.com/fw.bin\"}}"
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        assertThatThrownBy(() -> service.publishCommand(12L))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("firmware_version");
    }

    @Test
    void publishesOtaUpgradeWithRequiredMetadata() throws Exception {
        String checksum = "A".repeat(64);
        when(jdbcTemplate.queryForMap("select * from commands where id = ?", 13L)).thenReturn(Map.of(
            "id", 13L,
            "command_no", "CMD-005",
            "command_type", "OTA_UPGRADE",
            "target_type", "DTU",
            "target_id", 3L,
            "payload", "{\"target\":\"dtu\",\"params\":{\"firmware_url\":\"https://ota.example.com/fw.bin\",\"firmware_version\":\"v1.2.4\",\"file_size\":1048576,\"checksum\":\"%s\",\"checksum_type\":\"SHA256\",\"force_upgrade\":false}}".formatted(checksum)
        ));
        when(jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, 3L)).thenReturn("DTU_001");

        service.publishCommand(13L);

        JsonNode envelope = objectMapper.readTree(gateway.payload);
        assertThat(envelope.at("/payload/command").asText()).isEqualTo("OTA_UPGRADE");
        assertThat(envelope.at("/payload/params/firmware_version").asText()).isEqualTo("v1.2.4");
    }

    private static class RecordingGateway implements MqttGateway {

        private String topic;
        private String payload;
        private int qos;
        private boolean retained;

        @Override
        public void publish(String topic, String payload, int qos, boolean retained) {
            this.topic = topic;
            this.payload = payload;
            this.qos = qos;
            this.retained = retained;
        }
    }
}
