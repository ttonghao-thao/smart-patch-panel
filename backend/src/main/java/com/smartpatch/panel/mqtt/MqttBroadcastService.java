package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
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
    private final JdbcTemplate jdbcTemplate;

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

    public Map<String, Object> configOptions() {
        List<String> customerIds = jdbcTemplate.queryForList(
            "select distinct btrim(customer_id) from dtu_controllers where archived = false and record_source = 'MQTT' and customer_id is not null and btrim(customer_id) <> '' order by btrim(customer_id)",
            String.class
        );
        List<Map<String, Object>> dtus = jdbcTemplate.queryForList(
            """
            select id, code, name, customer_id as "customerId", online_status as "onlineStatus"
            from dtu_controllers
            where archived = false and record_source = 'MQTT'
              and customer_id is not null and btrim(customer_id) <> ''
            order by btrim(customer_id), code
            """
        );
        return Map.of("customerIds", customerIds, "dtus", dtus);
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

    public Long prepareConfiguration(String messageId, ObjectNode body, int expectedCount) {
        return jdbcTemplate.queryForObject("""
            insert into mqtt_broadcast_operations(message_id, operation_type, customer_id, config_version,
                payload, status, expected_count, expires_at)
            values (?, 'BROADCAST_CONFIG', ?, ?, ?::jsonb, 'PUBLISHING', ?, now() + interval '30 seconds')
            returning id
            """, Long.class, messageId, body.path("customer_id").asText(),
            body.path("config_version").asText(), body.toString(), expectedCount);
    }

    public String publishConfiguration(String messageId, ObjectNode body) {
        MqttRuntimeConfig mqtt = configService.current();
        ObjectNode envelope = baseEnvelope("CONFIG");
        envelope.put("msg_id", messageId);
        envelope.set("payload", body);
        String topic = mqtt.rootTopic() + "/broadcast/dtu/config";
        publish(topic, envelope, mqtt.qos(), false);
        return topic;
    }

    public Map<String, Object> configStatus(String messageId) {
        Map<String, Object> operation = jdbcTemplate.queryForMap(
            "select id, message_id, operation_type, customer_id, config_version, status, expected_count, response_count, published_at, expires_at, completed_at, error_message from mqtt_broadcast_operations where message_id = ?",
            messageId
        );
        if ("PUBLISHED".equals(operation.get("status")) && operation.get("expires_at") instanceof java.sql.Timestamp expires
            && expires.before(java.sql.Timestamp.from(Instant.now()))) {
            jdbcTemplate.update(
                "update mqtt_broadcast_operations set status = case when response_count > 0 then 'PARTIAL_TIMEOUT' else 'TIMED_OUT' end, completed_at = now(), updated_at = now() where message_id = ? and status = 'PUBLISHED'",
                messageId
            );
            operation = jdbcTemplate.queryForMap(
                "select id, message_id, operation_type, customer_id, config_version, status, expected_count, response_count, published_at, expires_at, completed_at, error_message from mqtt_broadcast_operations where message_id = ?",
                messageId
            );
        }
        Number operationId = (Number) operation.get("id");
        operation = new LinkedHashMap<>(operation);
        operation.put("responses", jdbcTemplate.queryForList(
            "select customer_id, dtu_code, response_msg_id, success, error_code, error_message, result, received_at from mqtt_broadcast_responses where operation_id = ? order by received_at asc, id asc",
            operationId.longValue()
        ));
        return operation;
    }

    private ObjectNode baseEnvelope(String type) {
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("msg_id", "BCAST-" + UUID.randomUUID());
        envelope.put("timestamp", Instant.now().toEpochMilli());
        envelope.put("dtu_id", "PLATFORM");
        envelope.put("type", type);
        return envelope;
    }

    private void publish(String topic, ObjectNode envelope, int qos, boolean retained) {
        try {
            mqttGateway.publish(topic, objectMapper.writeValueAsString(envelope), qos, retained);
        } catch (JsonProcessingException e) {
            throw new MqttProtocolException("Failed to serialize MQTT broadcast message", e);
        }
    }

}
