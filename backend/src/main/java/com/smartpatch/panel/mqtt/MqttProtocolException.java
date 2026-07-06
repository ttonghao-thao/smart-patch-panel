package com.smartpatch.panel.mqtt;

public class MqttProtocolException extends RuntimeException {

    public MqttProtocolException(String message) {
        super(message);
    }

    public MqttProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}
