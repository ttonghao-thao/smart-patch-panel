package com.smartpatch.panel.mqtt;

public interface MqttGateway {

    class PublishRejected extends MqttProtocolException {
        public PublishRejected(String message) {
            super(message);
        }
    }

    void publish(String topic, String payload, int qos, boolean retained);
}
