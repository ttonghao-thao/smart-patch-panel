package com.smartpatch.panel.mqtt;

public record MqttTopic(
    Kind kind,
    String customerId,
    String dtuId,
    String panelId
) {

    public enum Kind {
        DTU_REGISTER,
        DTU_STATUS,
        DTU_CONTROL,
        DTU_RESPONSE,
        PATCH_PANEL_EVENT,
        PATCH_PANEL_ALARM,
        PATCH_PANEL_STATUS,
        JUMPER_STATUS,
        ENV_SENSOR,
        BROADCAST_DISCOVER,
        BROADCAST_CONFIG
    }
}
