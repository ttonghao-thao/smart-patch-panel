package com.smartpatch.panel.mqtt;

import java.util.UUID;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.stereotype.Service;

@Service
public class PahoMqttConnectivityTester implements MqttConnectivityTester {

    private static final int CONNECTION_TIMEOUT_SECONDS = 8;

    @Override
    public Result test(MqttRuntimeConfig config) {
        MqttClient testClient = null;
        try {
            String clientId = config.clientId() + "-test-" + UUID.randomUUID().toString().substring(0, 8);
            testClient = new MqttClient(MqttBrokerUri.normalize(config.brokerUri()), clientId, new MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(false);
            options.setCleanSession(true);
            options.setConnectionTimeout(CONNECTION_TIMEOUT_SECONDS);
            options.setKeepAliveInterval(config.keepAliveSeconds());
            if (!config.username().isBlank()) {
                options.setUserName(config.username());
                options.setPassword(config.password().toCharArray());
            }
            testClient.connect(options);
            testClient.disconnect();
            return new Result(true, "MQTT 连接正常");
        } catch (MqttException | IllegalArgumentException ex) {
            return new Result(false, safeMessage(ex));
        } finally {
            if (testClient != null) {
                try {
                    testClient.close();
                } catch (MqttException ignored) {
                    // The connectivity result has already been determined.
                }
            }
        }
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? "MQTT 连接异常" : "MQTT 连接异常：" + message;
    }
}
