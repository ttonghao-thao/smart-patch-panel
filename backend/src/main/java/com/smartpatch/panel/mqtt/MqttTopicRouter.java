package com.smartpatch.panel.mqtt;

import java.util.Arrays;

public class MqttTopicRouter {

    private final String rootTopic;

    public MqttTopicRouter(String rootTopic) {
        this.rootTopic = normalize(rootTopic);
    }

    public MqttTopic parse(String topic) {
        String[] parts = Arrays.stream(normalize(topic).split("/"))
            .filter(part -> !part.isBlank())
            .toArray(String[]::new);
        if (parts.length < 3 || !rootTopic.equals(parts[0])) {
            throw new MqttProtocolException("MQTT topic root topic mismatch: " + topic);
        }
        if ("broadcast".equals(parts[1])) {
            return parseBroadcast(topic, parts);
        }
        return parseCustomerTopic(topic, parts);
    }

    private MqttTopic parseBroadcast(String topic, String[] parts) {
        if (parts.length == 4 && "dtu".equals(parts[2]) && "discover".equals(parts[3])) {
            return new MqttTopic(MqttTopic.Kind.BROADCAST_DISCOVER, null, null, null);
        }
        if (parts.length == 4 && "dtu".equals(parts[2]) && "config".equals(parts[3])) {
            return new MqttTopic(MqttTopic.Kind.BROADCAST_CONFIG, null, null, null);
        }
        throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
    }

    private MqttTopic parseCustomerTopic(String topic, String[] parts) {
        if (parts.length == 5 && "dtu".equals(parts[2])) {
            MqttTopic.Kind kind = switch (parts[4]) {
                case "register" -> MqttTopic.Kind.DTU_REGISTER;
                case "status" -> MqttTopic.Kind.DTU_STATUS;
                case "control" -> MqttTopic.Kind.DTU_CONTROL;
                case "response" -> MqttTopic.Kind.DTU_RESPONSE;
                default -> throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
            };
            return new MqttTopic(kind, parts[1], parts[3], null);
        }
        if (parts.length == 6 && "patchpanel".equals(parts[2])) {
            MqttTopic.Kind kind = switch (parts[5]) {
                case "event" -> MqttTopic.Kind.PATCH_PANEL_EVENT;
                case "alarm" -> MqttTopic.Kind.PATCH_PANEL_ALARM;
                case "status" -> MqttTopic.Kind.PATCH_PANEL_STATUS;
                default -> throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
            };
            return new MqttTopic(kind, parts[1], parts[3], parts[4]);
        }
        if (parts.length == 5 && "jumper".equals(parts[2]) && "status".equals(parts[4])) {
            return new MqttTopic(MqttTopic.Kind.JUMPER_STATUS, parts[1], parts[3], null);
        }
        if (parts.length == 5 && "env".equals(parts[2]) && "sensor".equals(parts[4])) {
            return new MqttTopic(MqttTopic.Kind.ENV_SENSOR, parts[1], parts[3], null);
        }
        throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
    }

    private String normalize(String value) {
        String normalized = value == null || value.isBlank() ? "线架系统" : value.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
