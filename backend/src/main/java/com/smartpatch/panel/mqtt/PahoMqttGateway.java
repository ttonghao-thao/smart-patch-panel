package com.smartpatch.panel.mqtt;

import com.smartpatch.panel.common.FailureDetails;
import java.nio.charset.StandardCharsets;
import java.util.Map;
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
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class PahoMqttGateway implements MqttGateway, SmartLifecycle {

    private final MqttClientConfigService configService;
    private final MqttInboundMessageService inboundMessageService;
    private volatile MqttClient client;
    private volatile boolean running;

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        connectIfConfigured();
    }

    @Scheduled(fixedDelayString = "${app.mqtt.connect-retry-ms:30000}",
        initialDelayString = "${app.mqtt.connect-retry-ms:30000}")
    public synchronized void retryInitialConnection() {
        // An existing client owns Paho's automatic reconnect after a successful connection.
        if (running && client == null) {
            connectIfConfigured();
        }
    }

    private void connectIfConfigured() {
        MqttRuntimeConfig config = configService.current();
        if (!config.enabled()) {
            log.info("MQTT client configuration is disabled");
            return;
        }
        try {
            String clientId = config.clientId() + "-" + UUID.randomUUID().toString().substring(0, 8);
            client = new MqttClient(config.brokerUri(), clientId, new MemoryPersistence());
            MqttClient connectingClient = client;
            client.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    if (!running || client != connectingClient) {
                        return;
                    }
                    configService.recordConnectionStatus(config.clientId(), true, "MQTT 连接正常");
                    subscribeAll(connectingClient, config);
                }

                @Override
                public void connectionLost(Throwable cause) {
                    if (!running || client != connectingClient) {
                        return;
                    }
                    configService.recordConnectionStatus(
                        config.clientId(),
                        false,
                        cause == null || cause.getMessage() == null ? "MQTT 连接已断开" : "MQTT 连接已断开：" + cause.getMessage()
                    );
                    log.warn("MQTT connection lost: {}", FailureDetails.describe(cause));
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handleMessage(topic, message);
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    log.debug("MQTT delivery complete: {}", token.getMessageId());
                }
            });
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(config.cleanSession());
            options.setConnectionTimeout(8);
            options.setKeepAliveInterval(config.keepAliveSeconds());
            if (!config.username().isBlank()) {
                options.setUserName(config.username());
                options.setPassword(config.password().toCharArray());
            }
            client.connect(options);
            running = true;
            configService.recordConnectionStatus(config.clientId(), true, "MQTT 连接正常");
            log.info("Connected to MQTT broker {}", config.brokerUri());
        } catch (MqttException | IllegalArgumentException e) {
            configService.recordConnectionStatus(config.clientId(), false, "MQTT 连接异常：" + safeMessage(e));
            closeClient();
            log.error("Failed to connect MQTT broker exception={}", FailureDetails.describe(e));
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        closeClient();
    }

    private void closeClient() {
        MqttClient currentClient = client;
        client = null;
        if (currentClient == null) {
            return;
        }
        try {
            if (currentClient.isConnected()) {
                currentClient.disconnect();
            }
        } catch (MqttException e) {
            log.warn("Failed to disconnect MQTT client: {}", FailureDetails.describe(e));
        } finally {
            try {
                currentClient.close();
            } catch (MqttException e) {
                log.warn("Failed to close MQTT client: {}", FailureDetails.describe(e));
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public synchronized void reload(MqttConfigChangedEvent event) {
        try {
            stop();
            start();
            log.info("Reloaded MQTT connection after config {} {}", event.configId(), event.operation());
        } catch (RuntimeException ex) {
            log.error("Failed to reload MQTT connection after config {} {} exception={}", event.configId(), event.operation(), FailureDetails.describe(ex));
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void publish(String topic, String payload, int qos, boolean retained) {
        int payloadBytes = payload.getBytes(StandardCharsets.UTF_8).length;
        log.debug(
            "MQTT outbound publish requested topic={} qos={} retained={} payloadBytes={} payload={}",
            topic,
            qos,
            retained,
            payloadBytes,
            payload
        );
        MqttClient publishingClient = client;
        if (publishingClient == null || !publishingClient.isConnected()) {
            log.error(
                "MQTT outbound publish rejected topic={} qos={} retained={} payloadBytes={} reason=client-not-connected",
                topic,
                qos,
                retained,
                payloadBytes
            );
            throw new MqttGateway.PublishRejected("MQTT 客户端未连接");
        }
        try {
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(qos);
            message.setRetained(retained);
            publishingClient.publish(topic, message);
            log.debug(
                "MQTT outbound publish accepted topic={} qos={} retained={} payloadBytes={}",
                topic,
                qos,
                retained,
                payloadBytes
            );
        } catch (MqttException e) {
            log.error(
                "MQTT outbound publish failed topic={} qos={} retained={} payloadBytes={} exception={}",
                topic,
                qos,
                retained,
                payloadBytes,
                FailureDetails.describe(e)
            );
            throw new MqttProtocolException("Failed to publish MQTT message to " + topic, e);
        }
    }

    void handleMessage(String topic, MqttMessage message) {
        byte[] payloadBytes = message.getPayload();
        String payload = new String(payloadBytes, StandardCharsets.UTF_8);
        log.debug(
            "MQTT inbound message received topic={} qos={} retained={} duplicate={} payloadBytes={} payload={}",
            topic,
            message.getQos(),
            message.isRetained(),
            message.isDuplicate(),
            payloadBytes.length,
            payload
        );
        try {
            Map<String, Object> result = inboundMessageService.receive(
                topic,
                payload,
                message.getQos(),
                message.isRetained(),
                message.isDuplicate()
            );
            log.debug(
                "MQTT inbound message processed topic={} msgId={} kind={} duplicate={}",
                topic,
                result.getOrDefault("msgId", "-"),
                result.getOrDefault("kind", "-"),
                result.getOrDefault("duplicate", false)
            );
        } catch (RuntimeException ex) {
            log.error("Failed to process MQTT message topic={} payloadBytes={} exception={}", topic, payloadBytes.length, FailureDetails.describe(ex));
        }
    }

    private void subscribeAll(MqttClient subscribingClient, MqttRuntimeConfig config) {
        try {
            String root = config.rootTopic();
            int qos = config.qos();
            for (SubscriptionSpec subscription : subscriptionSpecs(root, qos)) {
                subscribingClient.subscribe(subscription.topic(), subscription.qos());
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

    private String safeMessage(Exception ex) {
        return ex.getMessage() == null || ex.getMessage().isBlank() ? ex.getClass().getSimpleName() : ex.getMessage();
    }
}
