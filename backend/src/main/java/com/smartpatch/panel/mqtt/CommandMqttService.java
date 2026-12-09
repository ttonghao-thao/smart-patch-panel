package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CommandMqttService {

    private final JdbcTemplate jdbcTemplate;
    private final MqttGateway mqttGateway;
    private final ObjectMapper objectMapper;
    private final MqttClientConfigService configService;

    public Map<String, Object> publishCommand(Long commandId) {
        return publishCommand(commandId, false);
    }

    public Map<String, Object> publishPreparedConfiguration(Long commandId) {
        return publishCommand(commandId, true);
    }

    private Map<String, Object> publishCommand(Long commandId, boolean prepared) {
        MqttRuntimeConfig mqttConfig = configService.current();
        Map<String, Object> command = jdbcTemplate.queryForMap("select * from commands where id = ?", commandId);
        String commandNo = stringValue(command.get("command_no"), "CMD-" + commandId);
        String commandType = stringValue(command.get("command_type"), "QUERY_DTU_STATUS");
        JsonNode payloadConfig = parsePayload(command.get("payload"));
        String dtuCode = resolveDtuCode(command, payloadConfig);
        String customerId = text(payloadConfig, "customer_id", mqttConfig.customerId());
        if (customerId == null || customerId.isBlank()) {
            throw new MqttProtocolException("Directed MQTT command requires customer_id");
        }
        String target = text(payloadConfig, "target", defaultTarget(command, payloadConfig));
        JsonNode params = payloadConfig.has("params") && payloadConfig.get("params").isObject()
            ? payloadConfig.get("params")
            : objectMapper.createObjectNode();
        MqttProtocolValidator.validateCommand(commandType, target, params);

        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("msg_id", commandNo);
        envelope.put("timestamp", Instant.now().toEpochMilli());
        envelope.put("dtu_id", dtuCode);
        envelope.put("type", "CONTROL");
        ObjectNode body = envelope.putObject("payload");
        body.put("command", commandType);
        body.put("target", target);
        body.set("params", params);

        String topic = mqttConfig.rootTopic() + "/" + customerId + "/dtu/" + dtuCode + "/control";
        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new MqttProtocolException("Failed to serialize MQTT command", e);
        }
        mqttGateway.publish(topic, json, mqttConfig.qos(), false);
        if (prepared) {
            jdbcTemplate.update("""
                update commands set published_at = clock_timestamp(),
                    status = case when status = 'pending' then 'running' else status end,
                    response_stage = coalesce(response_stage, 'PUBLISHED'),
                    deadline_at = coalesce(deadline_at, clock_timestamp() + interval '60 seconds'),
                    updated_at = now()
                where id = ?
                """, commandId);
            jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'published', ?)",
                commandId, "MQTT command published to " + topic);
            return Map.of("id", commandId, "mqttTopic", topic, "mqttMsgId", commandNo, "status", "running");
        }
        jdbcTemplate.update(
            """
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
            """,
            commandNo,
            customerId,
            dtuCode,
            "all".equals(target) || "dtu".equals(target) ? null : target,
            commandType.equals("OTA_UPGRADE") ? 3600 : 60,
            commandId
        );
        jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'running', ?)", commandId, "MQTT command published to " + topic);
        return Map.of(
            "id", commandId,
            "mqttTopic", topic,
            "mqttMsgId", commandNo,
            "status", "running"
        );
    }

    private JsonNode parsePayload(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(String.valueOf(value));
        } catch (JsonProcessingException e) {
            throw new MqttProtocolException("Command payload must be valid JSON", e);
        }
    }

    private String resolveDtuCode(Map<String, Object> command, JsonNode payload) {
        String fromPayload = text(payload, "dtu_id", text(payload, "dtu_code", null));
        if (fromPayload != null) {
            return fromPayload;
        }
        String targetType = stringValue(command.get("target_type"), "");
        Object targetId = command.get("target_id");
        if ("DTU".equalsIgnoreCase(targetType) && targetId instanceof Number number) {
            return jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, number.longValue());
        }
        throw new MqttProtocolException("Command target must resolve to a DTU code");
    }

    private String defaultTarget(Map<String, Object> command, JsonNode payload) {
        String panel = text(payload, "panel_id", null);
        if (panel != null) {
            return panel;
        }
        String commandType = stringValue(command.get("command_type"), "");
        if (commandType.startsWith("QUERY_DTU") || commandType.equals("REBOOT") || commandType.equals("OTA_UPGRADE")) {
            return "dtu";
        }
        return "all";
    }

    private String text(JsonNode node, String field, String defaultValue) {
        if (node != null && node.hasNonNull(field) && !node.get(field).asText().isBlank()) {
            return node.get(field).asText();
        }
        return defaultValue;
    }

    private String stringValue(Object value, String defaultValue) {
        if (value == null || String.valueOf(value).isBlank()) {
            return defaultValue;
        }
        return String.valueOf(value);
    }
}
