package com.smartpatch.panel.mqtt;

import java.util.Arrays;

public final class MqttRootTopic {

    private MqttRootTopic() {
    }

    public static String normalize(String value) {
        String normalized = value == null || value.isBlank() ? "线架系统" : value.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isBlank() || normalized.startsWith("/") || normalized.contains("//")) {
            throw new IllegalArgumentException("MQTT 根 Topic 不能包含空层级或以 / 开头");
        }
        if (normalized.indexOf('#') >= 0 || normalized.indexOf('+') >= 0) {
            throw new IllegalArgumentException("MQTT 根 Topic 不能包含通配符 # 或 +");
        }
        if (Arrays.stream(normalized.split("/", -1)).anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("MQTT 根 Topic 的每个层级都不能为空");
        }
        return normalized;
    }
}
