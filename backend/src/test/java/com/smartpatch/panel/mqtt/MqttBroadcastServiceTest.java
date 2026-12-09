package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttBroadcastServiceTest {

    private final RecordingGateway gateway = new RecordingGateway();
    private final MqttProperties properties = new MqttProperties();
    private final MqttClientConfigService configService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final MqttDiscoveryTracker discoveryTracker = org.mockito.Mockito.mock(MqttDiscoveryTracker.class);
    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MqttBroadcastService service = new MqttBroadcastService(gateway, configService, objectMapper, discoveryTracker, jdbcTemplate);

    MqttBroadcastServiceTest() {
        when(configService.current()).thenAnswer(invocation -> MqttClientConfigService.fromProperties(properties));
    }

    @Test
    void discoverBroadcastUsesPlatformEnvelopeAndRequestPayload() throws Exception {
        properties.setRootTopic("线架系统");
        properties.setDefaultCustomerId("CUST_001");
        when(configService.current()).thenReturn(new MqttRuntimeConfig(
            true,
            "tcp://mosquitto:1883",
            "smart-patch-panel-nms",
            "",
            "",
            "线架系统",
            "CUST_001",
            0,
            java.util.List.of("CUST_001", "TENANT_A"),
            1,
            60,
            true,
            false
        ));

        Map<String, Object> result = service.discover("TENANT_A");

        JsonNode envelope = objectMapper.readTree(gateway.payload);
        assertThat(gateway.topic).isEqualTo("线架系统/broadcast/dtu/discover");
        assertThat(gateway.qos).isEqualTo(1);
        assertThat(gateway.retained).isFalse();
        assertThat(envelope.get("dtu_id").asText()).isEqualTo("PLATFORM");
        assertThat(envelope.get("type").asText()).isEqualTo("DISCOVER");
        assertThat(envelope.at("/payload/request_id").asText()).isEqualTo(envelope.get("msg_id").asText());
        assertThat(envelope.at("/payload/customer_id").asText()).isEqualTo("TENANT_A");
        assertThat(result.get("msgId")).isEqualTo(envelope.get("msg_id").asText());
        assertThat(result.get("status")).isEqualTo("PUBLISHED");
        org.mockito.Mockito.verify(discoveryTracker).begin(
            envelope.get("msg_id").asText(),
            "TENANT_A",
            "线架系统/broadcast/dtu/discover"
        );
        org.mockito.Mockito.verify(discoveryTracker).markPublished(envelope.get("msg_id").asText());
    }

    @Test
    void discoverBroadcastRejectsUnknownCustomerIdForScopedConfig() {
        assertThatThrownBy(() -> service.discover("UNKNOWN"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void discoverBroadcastUsesBlankCustomerIdForUnscopedConfig() throws Exception {
        when(configService.current()).thenReturn(new MqttRuntimeConfig(
            true,
            "tcp://mosquitto:1883",
            "smart-patch-panel-nms",
            "",
            "",
            "线架系统",
            "",
            0,
            java.util.List.of(),
            1,
            60,
            true,
            false
        ));

        service.discover(null);

        JsonNode envelope = objectMapper.readTree(gateway.payload);
        assertThat(envelope.at("/payload/customer_id").asText()).isEmpty();
    }

    @Test
    void publishesPreparedBroadcastWithOriginalMessageId() throws Exception {
        properties.setRootTopic("线架系统");
        var body = objectMapper.createObjectNode().put("customer_id", "CUST_001").put("config_version", "2026061701");
        body.putObject("items").put("heartbeat_interval", 60);
        service.publishConfiguration("BCAST-prepared", body);
        JsonNode envelope = objectMapper.readTree(gateway.payload);
        assertThat(gateway.topic).isEqualTo("线架系统/broadcast/dtu/config");
        assertThat(gateway.retained).isFalse();
        assertThat(envelope.path("msg_id").asText()).isEqualTo("BCAST-prepared");
        assertThat(envelope.path("dtu_id").asText()).isEqualTo("PLATFORM");
        assertThat(envelope.path("type").asText()).isEqualTo("CONFIG");
        assertThat(envelope.path("payload")).isEqualTo(body);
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
