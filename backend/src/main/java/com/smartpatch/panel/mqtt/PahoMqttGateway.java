package com.smartpatch.panel.mqtt;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.mqtt", name = "enabled", havingValue = "true")
public class PahoMqttGateway implements MqttGateway, SmartLifecycle {

    private final MqttProperties properties;
    private final MqttClientConfigService configService;
    private final MqttMessageProcessor processor;
    private MqttClient client;
    private volatile boolean running;

    @Override
    public void start() {
        try {
            MqttRuntimeConfig config = configService.current();
            String clientId = config.clientId() + "-" + UUID.randomUUID().toString().substring(0, 8);
            client = new MqttClient(config.brokerUri(), clientId, new MemoryPersistence());
            client.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    subscribeAll(config);
                }

                @Override
                public void connectionLost(Throwable cause) {
                    log.warn("MQTT connection lost: {}", cause == null ? "unknown" : cause.getMessage());
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                    try {
                        processor.process(topic, payload);
                    } catch (RuntimeException ex) {
                        log.error("Failed to process MQTT message topic={}", topic, ex);
                    }
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    log.debug("MQTT delivery complete: {}", token.getMessageId());
                }
            });
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(config.cleanSession());
            options.setKeepAliveInterval(config.keepAliveSeconds());
            if (!config.username().isBlank()) {
                options.setUserName(config.username());
                options.setPassword(config.password().toCharArray());
            }
            client.connect(options);
            running = true;
            log.info("Connected to MQTT broker {}", config.brokerUri());
        } catch (MqttException e) {
            throw new MqttProtocolException("Failed to connect MQTT broker " + configService.current().brokerUri(), e);
        }
    }

    @Override
    public void stop() {
        if (client == null) {
            return;
        }
        try {
            client.disconnect();
            client.close();
        } catch (MqttException e) {
            log.warn("Failed to close MQTT client: {}", e.getMessage());
        } finally {
            running = false;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void publish(String topic, String payload, int qos, boolean retained) {
        if (client == null || !client.isConnected()) {
            throw new MqttProtocolException("MQTT client is not connected");
        }
        try {
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(qos);
            message.setRetained(retained);
            client.publish(topic, message);
        } catch (MqttException e) {
            throw new MqttProtocolException("Failed to publish MQTT message to " + topic, e);
        }
    }

    private void subscribeAll(MqttRuntimeConfig config) {
        try {
            String root = config.rootTopic();
            int qos = config.qos();
            for (SubscriptionSpec subscription : subscriptionSpecs(root, qos)) {
                client.subscribe(subscription.topic(), subscription.qos());
            }
            log.info("Subscribed DTU MQTT topics under {}", root);
        } catch (MqttException e) {
            throw new MqttProtocolException("Failed to subscribe MQTT topics", e);
        }
    }

    static SubscriptionSpec[] subscriptionSpecs(String root, int qos) {
        return new SubscriptionSpec[] {
            new SubscriptionSpec(root + "/+/dtu/+/register", qos),
            new SubscriptionSpec(root + "/+/dtu/+/status", qos),
            new SubscriptionSpec(root + "/+/dtu/+/response", qos),
            new SubscriptionSpec(root + "/+/patchpanel/+/+/event", qos),
            new SubscriptionSpec(root + "/+/patchpanel/+/+/alarm", qos),
            new SubscriptionSpec(root + "/+/patchpanel/+/+/status", 0),
            new SubscriptionSpec(root + "/+/jumper/+/status", qos),
            new SubscriptionSpec(root + "/+/env/+/sensor", 0)
        };
    }

    record SubscriptionSpec(String topic, int qos) {
    }
}
