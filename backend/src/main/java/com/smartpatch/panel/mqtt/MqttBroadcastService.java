package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
    private final NmsCommandDispatchService commandDispatchService;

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

    public Map<String, Object> config(Map<String, Object> payload) {
        return config(payload, "system");
    }

    public Map<String, Object> config(Map<String, Object> payload, String operator) {
        ObjectNode requested = objectMapper.valueToTree(payload == null ? Map.of() : payload);
        String scope = requested.path("scope").asText("ALL").trim().toUpperCase(java.util.Locale.ROOT);
        if ("SELECTED".equals(scope)) {
            return configSelected(requested, operator);
        }
        if (!"ALL".equals(scope)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "配置下发范围必须是 ALL 或 SELECTED");
        }
        MqttRuntimeConfig mqttConfig = configService.current();
        ObjectNode envelope = baseEnvelope("CONFIG");
        ObjectNode body = requested.deepCopy();
        body.remove(List.of("scope", "dtu_ids"));
        validateConfigPayload(body);
        envelope.set("payload", body);
        String topic = mqttConfig.rootTopic() + "/broadcast/dtu/config";
        String messageId = envelope.get("msg_id").asText();
        String customerId = body.path("customer_id").asText("").trim();
        int expectedCount = expectedDtuCount(customerId);
        if (expectedCount == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户ID必须来自已注册 DTU");
        }
        jdbcTemplate.update(
            """
            insert into mqtt_broadcast_operations(message_id, operation_type, customer_id, config_version, payload, status, expected_count, expires_at)
            values (?, 'BROADCAST_CONFIG', ?, ?, ?::jsonb, 'PUBLISHING', ?, now() + interval '30 seconds')
            """,
            messageId,
            customerId,
            body.path("config_version").asText(),
            body.toString(),
            expectedCount
        );
        try {
            publish(topic, envelope, mqttConfig.qos(), false);
            jdbcTemplate.update(
                "update mqtt_broadcast_operations set status = case when expected_count = 0 then 'COMPLETED' else 'PUBLISHED' end, published_at = now(), completed_at = case when expected_count = 0 then now() else completed_at end, updated_at = now() where message_id = ?",
                messageId
            );
        } catch (RuntimeException error) {
            jdbcTemplate.update(
                "update mqtt_broadcast_operations set status = 'FAILED', error_message = ?, updated_at = now() where message_id = ?",
                safeMessage(error),
                messageId
            );
            throw error;
        }
        return Map.of(
            "topic", topic,
            "msgId", messageId,
            "type", "CONFIG",
            "status", "PUBLISHED",
            "expectedCount", expectedCount,
            "expiresInSeconds", 30
        );
    }

    private Map<String, Object> configSelected(ObjectNode requested, String operator) {
        ObjectNode validationBody = requested.deepCopy();
        validationBody.remove(List.of("scope", "dtu_ids"));
        validateConfigPayload(validationBody);
        ObjectNode params = validationBody.deepCopy();
        params.remove("customer_id");
        JsonNode idsNode = requested.get("dtu_ids");
        if (idsNode == null || !idsNode.isArray() || idsNode.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择至少一个 DTU");
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (JsonNode idNode : idsNode) {
            if (!idNode.canConvertToLong() || idNode.asLong() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DTU id 必须是正整数");
            }
            ids.add(idNode.asLong());
        }
        String customerId = requested.path("customer_id").asText("").trim();
        if (customerId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择租户ID");
        }
        List<Object> queryArgs = new ArrayList<>(ids);
        queryArgs.add(customerId);
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        Integer validCount = jdbcTemplate.queryForObject(
            "select count(*) from dtu_controllers where id in (" + placeholders + ") and archived = false and record_source = 'MQTT' and btrim(customer_id) = ?",
            Integer.class,
            queryArgs.toArray()
        );
        if (validCount == null || validCount != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所选 DTU 必须全部属于当前租户且为有效 MQTT 设备");
        }
        List<Map<String, Object>> commands = new ArrayList<>();
        int published = 0;
        for (Long dtuId : ids) {
            try {
                Map<String, Object> command = new LinkedHashMap<>(commandDispatchService.dispatchDtuCommand(
                    dtuId, "APPLY_DTU_CONFIG", "dtu", params, operator
                ));
                command.put("dtuId", dtuId);
                command.put("success", true);
                commands.add(command);
                published++;
            } catch (RuntimeException error) {
                commands.add(Map.of("dtuId", dtuId, "success", false, "error", safeMessage(error)));
            }
        }
        String status = published == ids.size() ? "PUBLISHED" : published == 0 ? "FAILED" : "PARTIAL_FAILED";
        return Map.of(
            "scope", "SELECTED",
            "type", "APPLY_DTU_CONFIG",
            "status", status,
            "expectedCount", commands.size(),
            "publishedCount", published,
            "commands", commands
        );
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

    private int expectedDtuCount(String customerId) {
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from dtu_controllers where archived = false and record_source = 'MQTT' and (? = '' or btrim(customer_id) = ?)",
            Integer.class,
            customerId,
            customerId
        );
        return count == null ? 0 : count;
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
        requireStringField(payload, "customer_id", false);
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

    private String safeMessage(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
            ? error.getClass().getSimpleName()
            : error.getMessage();
    }
}
