package com.smartpatch.panel.mqtt;

public interface MqttConnectivityTester {

    Result test(MqttRuntimeConfig config);

    record Result(boolean normal, String message) {
    }
}
