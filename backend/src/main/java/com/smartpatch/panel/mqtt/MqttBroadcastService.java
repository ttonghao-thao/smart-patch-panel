package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class MqttBroadcastService {

    private final MqttGateway mqttGateway;
    private final MqttClientConfigService configService;
    private final ObjectMapper objectMapper;
    private final MqttDiscoveryTracker discoveryTracker;
    private final MqttBroadcastConfigTaskService broadcastConfigTaskService;

    public Map<String, Object> discover(String customerId) {
        MqttRuntimeConfig mqttConfig = configService.current();
        String effectiveCustomerId = resolveDiscoverCustomer(customerId, mqttConfig);
        ObjectNode envelope = baseEnvelope("DISCOVER");
        ObjectNode payload = envelope.putObject("payload");
        payload.put("request_id", envelope.get("msg_id").asText());
        payload.put("customer_id", effectiveCustomerId);
        String topic = mqttConfig.rootTopic() + "/broadcast/dtu/discover";
        String requestId = envelope.get("msg_id").asText();
        discoveryTracker.begin(requestId, effectiveCustomerId, topic);
        try {
            publish(topic, envelope, mqttConfig.qos(), false);
            discoveryTracker.markPublished(requestId);
        } catch (RuntimeException error) {
            discoveryTracker.markFailed(requestId, error);
            throw error;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("topic", topic);
        result.put("msgId", requestId);
        result.put("requestId", requestId);
        result.put("type", "DISCOVER");
        result.put("status", "PUBLISHED");
        result.put("responseCount", 0);
        result.put("timeoutSeconds", MqttDiscoveryTracker.RESPONSE_TIMEOUT_SECONDS);
        return result;
    }

    public Map<String, Object> discoveryStatus(String requestId) {
        return discoveryTracker.status(requestId);
    }

    private String resolveDiscoverCustomer(String customerId, MqttRuntimeConfig mqttConfig) {
        String effectiveCustomerId = customerId == null ? "" : customerId.trim();
        if (effectiveCustomerId.isBlank()) {
            return mqttConfig.customerId() == null ? "" : mqttConfig.customerId().trim();
        }
        if (mqttConfig.customerId() != null
            && !mqttConfig.customerId().isBlank()
            && !mqttConfig.customerIds().contains(effectiveCustomerId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "customer_id 未在 MQTT 客户端配置中启用");
        }
        return effectiveCustomerId;
    }

    public Map<String, Object> config(Map<String, Object> payload, String operator) {
        MqttRuntimeConfig mqttConfig = configService.current();
        ObjectNode envelope = baseEnvelope("CONFIG");
        ObjectNode body = objectMapper.valueToTree(payload == null ? Map.of() : payload);
        validateConfigPayload(body);
        envelope.set("payload", body);
        String topic = mqttConfig.rootTopic() + "/broadcast/dtu/config";
        String requestId = envelope.get("msg_id").asText();
        Map<String, Object> task = broadcastConfigTaskService.begin(requestId, body, operator);
        try {
            publish(topic, envelope, mqttConfig.qos(), false);
            broadcastConfigTaskService.markPublished(requestId);
        } catch (RuntimeException error) {
            broadcastConfigTaskService.markFailed(requestId, error);
            throw error;
        }
        Map<String, Object> result = new LinkedHashMap<>(task);
        result.put("topic", topic);
        result.put("msgId", requestId);
        result.put("requestId", requestId);
        result.put("type", "CONFIG");
        result.put("status", "PUBLISHED");
        return result;
    }

    private ObjectNode baseEnvelope(String type) {
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("msg_id", "BCAST-" + UUID.randomUUID());
        envelope.put("timestamp", Instant.now().toEpochMilli());
        envelope.put("dtu_id", "PLATFORM");
        envelope.put("type", type);
        return envelope;
    }

    private void validateConfigPayload(ObjectNode payload) {
        requireStringField(payload, "customer_id", true);
        MqttProtocolValidator.requireText(payload, "config_version");
        if (payload.hasNonNull("force_apply") && !payload.get("force_apply").isBoolean()) {
            throw new MqttProtocolException("Invalid MQTT config field: force_apply");
        }
        if (!payload.has("items") || !payload.get("items").isObject()) {
            throw new MqttProtocolException("Missing MQTT config field: items");
        }
        Iterator<Map.Entry<String, JsonNode>> fields = payload.get("items").fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            validateConfigItem(field.getKey(), field.getValue());
        }
    }

    private void validateConfigItem(String key, JsonNode value) {
        switch (key) {
            case "heartbeat_interval" -> requireIntRange(key, value, 10, 3600);
            case "poll_interval_ms" -> requireIntRange(key, value, 100, 10000);
            case "modbus_timeout_ms" -> requireIntRange(key, value, 200, 5000);
            case "mqtt_keepalive" -> requireIntRange(key, value, 10, 300);
            case "event_debounce_ms" -> requireIntRange(key, value, 0, 5000);
            case "alarm_enabled" -> {
                if (value == null || !value.isBoolean()) {
                    throw new MqttProtocolException("Invalid MQTT config item alarm_enabled");
                }
            }
            default -> throw new MqttProtocolException("Unsupported MQTT config item: " + key);
        }
    }

    private void requireIntRange(String key, JsonNode value, int min, int max) {
        if (value == null || !value.canConvertToInt()) {
            throw new MqttProtocolException("Invalid MQTT config item " + key);
        }
        int intValue = value.asInt();
        if (intValue < min || intValue > max) {
            throw new MqttProtocolException("MQTT config item " + key + " out of range [" + min + ", " + max + "]");
        }
    }

    private void requireStringField(JsonNode payload, String field, boolean allowBlank) {
        if (payload == null || !payload.hasNonNull(field) || !payload.get(field).isTextual()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        if (!allowBlank && payload.get(field).asText().isBlank()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
    }

    private void publish(String topic, ObjectNode envelope, int qos, boolean retained) {
        try {
            mqttGateway.publish(topic, objectMapper.writeValueAsString(envelope), qos, retained);
        } catch (JsonProcessingException e) {
            throw new MqttProtocolException("Failed to serialize MQTT broadcast message", e);
        }
    }
}
