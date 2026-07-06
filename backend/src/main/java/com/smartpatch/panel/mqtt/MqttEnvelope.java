package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.databind.JsonNode;

public record MqttEnvelope(
    String msgId,
    Long timestamp,
    String dtuId,
    String type,
    JsonNode payload
) {
}
