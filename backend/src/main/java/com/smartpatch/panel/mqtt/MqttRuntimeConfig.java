package com.smartpatch.panel.mqtt;

import java.util.List;

public record MqttRuntimeConfig(
    boolean enabled,
    String brokerUri,
    String clientId,
    String username,
    String password,
    String rootTopic,
    String customerId,
    int customerType,
    List<String> customerIds,
    int qos,
    int keepAliveSeconds,
    boolean cleanSession,
    boolean tlsEnabled
) {
}
