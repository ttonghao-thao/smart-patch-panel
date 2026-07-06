package com.smartpatch.panel.mqtt;

public interface MqttGateway {

    void publish(String topic, String payload, int qos, boolean retained);
}
