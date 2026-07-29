package com.smartpatch.panel.mqtt;

public record MqttConfigChangedEvent(Long configId, String operation) {
}
