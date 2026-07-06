package com.smartpatch.panel.mqtt;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = "enabled", havingValue = "false")
public class DisabledMqttGateway implements MqttGateway {

    @Override
    public void publish(String topic, String payload, int qos, boolean retained) {
        throw new MqttProtocolException("MQTT is disabled by app.mqtt.enabled=false");
    }
}
