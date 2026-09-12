package com.smartpatch.panel.mqtt;

import java.util.function.Supplier;

public class MqttTopicRouter {

    private final Supplier<String> rootTopicSupplier;

    public MqttTopicRouter(String rootTopic) {
        String normalizedRootTopic = MqttRootTopic.normalize(rootTopic);
        this.rootTopicSupplier = () -> normalizedRootTopic;
    }

    public MqttTopicRouter(Supplier<String> rootTopicSupplier) {
        this.rootTopicSupplier = rootTopicSupplier;
    }

    public MqttTopic parse(String topic) {
        String rootTopic = MqttRootTopic.normalize(rootTopicSupplier.get());
        String normalizedTopic = topic == null ? "" : topic.trim();
        String prefix = rootTopic + "/";
        if (!normalizedTopic.startsWith(prefix)) {
            throw new MqttProtocolException("MQTT topic root topic mismatch: " + topic);
        }
        String[] parts = normalizedTopic.substring(prefix.length()).split("/", -1);
        if (parts.length < 3 || java.util.Arrays.stream(parts).anyMatch(String::isBlank)) {
            throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
        }
        if ("broadcast".equals(parts[0])) {
            return parseBroadcast(topic, parts);
        }
        return parseCustomerTopic(topic, parts);
    }

    private MqttTopic parseBroadcast(String topic, String[] parts) {
        if (parts.length == 3 && "dtu".equals(parts[1]) && "discover".equals(parts[2])) {
            return new MqttTopic(MqttTopic.Kind.BROADCAST_DISCOVER, null, null, null);
        }
        if (parts.length == 3 && "dtu".equals(parts[1]) && "config".equals(parts[2])) {
            return new MqttTopic(MqttTopic.Kind.BROADCAST_CONFIG, null, null, null);
        }
        throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
    }

    private MqttTopic parseCustomerTopic(String topic, String[] parts) {
        if (parts.length == 4 && "dtu".equals(parts[1])) {
            MqttTopic.Kind kind = switch (parts[3]) {
                case "register" -> MqttTopic.Kind.DTU_REGISTER;
                case "status" -> MqttTopic.Kind.DTU_STATUS;
                case "control" -> MqttTopic.Kind.DTU_CONTROL;
                case "response" -> MqttTopic.Kind.DTU_RESPONSE;
                default -> throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
            };
            return new MqttTopic(kind, parts[0], parts[2], null);
        }
        if (parts.length == 5 && "patchpanel".equals(parts[1])) {
            MqttTopic.Kind kind = switch (parts[4]) {
                case "event" -> MqttTopic.Kind.PATCH_PANEL_EVENT;
                case "alarm" -> MqttTopic.Kind.PATCH_PANEL_ALARM;
                case "status" -> MqttTopic.Kind.PATCH_PANEL_STATUS;
                default -> throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
            };
            return new MqttTopic(kind, parts[0], parts[2], parts[3]);
        }
        if (parts.length == 4 && "jumper".equals(parts[1]) && "status".equals(parts[3])) {
            return new MqttTopic(MqttTopic.Kind.JUMPER_STATUS, parts[0], parts[2], null);
        }
        if (parts.length == 4 && "env".equals(parts[1]) && "sensor".equals(parts[3])) {
            return new MqttTopic(MqttTopic.Kind.ENV_SENSOR, parts[0], parts[2], null);
        }
        throw new MqttProtocolException("Unsupported MQTT topic: " + topic);
    }
}
