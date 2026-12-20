package com.smartpatch.panel.mqtt;

import com.smartpatch.panel.common.FailureDetails;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
public class PahoMqttGateway implements MqttGateway, SmartLifecycle {

    private final MqttClientConfigService configService;
    private final MqttInboundMessageService inboundMessageService;
    private volatile MqttClient client;
    private volatile boolean running;

    private static final int MAX_RETRIES = 10;
    private final ScheduledExecutorService worker;
    private ScheduledFuture<?> pending;
    private long generation;
    private MqttRuntimeConfig connectedConfig;

    @Autowired
    public PahoMqttGateway(MqttClientConfigService configService, MqttInboundMessageService inboundMessageService) {
        this(configService, inboundMessageService, Executors.newSingleThreadScheduledExecutor(r ->
            new Thread(r, "mqtt-connection")));
    }

    PahoMqttGateway(MqttClientConfigService configService, MqttInboundMessageService inboundMessageService,
                    ScheduledExecutorService worker) {
        this.configService = configService;
        this.inboundMessageService = inboundMessageService;
        this.worker = worker;
    }

    @Override
    public synchronized void start() {
        if (!running) {
            running = true;
            schedule(0);
        }
    }

    private void schedule(int retry) {
        long expected = ++generation;
        pending = worker.schedule(() -> {
            synchronized (this) {
                if (running && expected == generation) {
                    pending = null;
                    try {
                        connect(configService.current(), retry);
                    } catch (RuntimeException ex) {
                        log.error("MQTT connection task failed: {}", FailureDetails.describe(ex));
                    }
                }
            }
        }, retry == 0 ? 0 : 30, TimeUnit.SECONDS);
    }

    private void cancelPending() {
        generation++;
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    synchronized MqttConnectivityTester.Result testActive(MqttRuntimeConfig config) {
        if (!running || !config.enabled() || !config.equals(configService.current())) {
            return new MqttConnectivityTester.Result(false, "MQTT 活动配置已变化或服务已停止，请刷新");
        }
        if (config.equals(connectedConfig) && client != null && client.isConnected()) {
            return status(config, true, "MQTT 已连接并订阅");
        }
        cancelPending();
        closeClient();
        return connect(config, 0);
    }

    private MqttConnectivityTester.Result connect(MqttRuntimeConfig config, int retry) {
        if (!config.enabled()) {
            return new MqttConnectivityTester.Result(false, "MQTT 配置未启用");
        }
        try {
            String clientId = config.clientId() + "-" + UUID.randomUUID().toString().substring(0, 8);
            client = new MqttClient(config.brokerUri(), clientId, new MemoryPersistence());
            MqttClient connectingClient = client;
            client.setCallback(new MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                    // Paho must finish its callback before disconnect/close can complete.
                    if (running && client == connectingClient) {
                        worker.execute(() -> onConnectionLost(connectingClient, config, cause));
                    }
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
            options.setAutomaticReconnect(false);
            options.setCleanSession(config.cleanSession());
            options.setConnectionTimeout(8);
            options.setKeepAliveInterval(config.keepAliveSeconds());
            if (!config.username().isBlank()) {
                options.setUserName(config.username());
                options.setPassword(config.password().toCharArray());
            }
            client.connect(options);
            connectingClient.setTimeToWait(8000);
            subscribeAll(connectingClient, config);
            connectingClient.setTimeToWait(-1);
            connectedConfig = config;
        } catch (MqttException | IllegalArgumentException | MqttProtocolException e) {
            closeClient();
            log.warn("MQTT connection or subscription failed retry={}/{} exception={}",
                retry, MAX_RETRIES, FailureDetails.describe(e));
            String reason = e instanceof MqttProtocolException ? "MQTT 订阅失败，请检查 Topic 权限" :
                "MQTT 连接失败，请检查 Broker 地址、网络及凭据";
            if (retry < MAX_RETRIES) {
                schedule(retry + 1);
                return status(config, false, reason + "，30 秒后重试（" + (retry + 1) + "/10）");
            }
            return status(config, false, reason + "，已重试 10 次，请使用测试连接");
        }
        log.info("Connected to MQTT broker {}", config.brokerUri());
        return status(config, true, "MQTT 已连接并订阅");
    }

    private synchronized void onConnectionLost(MqttClient source, MqttRuntimeConfig config, Throwable cause) {
        if (running && client == source) {
            closeClient();
            schedule(1);
            log.warn("MQTT connection lost: {}", FailureDetails.describe(cause));
            status(config, false, "MQTT 连接已断开，30 秒后重试（1/10）");
        }
    }

    private MqttConnectivityTester.Result status(MqttRuntimeConfig config, boolean normal, String message) {
        configService.recordConnectionStatus(config.clientId(), config.brokerUri(), normal, message);
        return new MqttConnectivityTester.Result(normal, message);
    }

    @PreDestroy
    void destroy() {
        stop();
        worker.shutdownNow();
    }

    @Override
    public synchronized void stop() {
        running = false;
        cancelPending();
        closeClient();
    }

    private void closeClient() {
        MqttClient currentClient = client;
        client = null;
        connectedConfig = null;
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
}
