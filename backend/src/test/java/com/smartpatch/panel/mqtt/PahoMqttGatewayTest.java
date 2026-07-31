package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.test.util.ReflectionTestUtils;

class PahoMqttGatewayTest {

    private final MqttClientConfigService configService = mock(MqttClientConfigService.class);
    private final MqttInboundMessageService inboundMessageService = mock(MqttInboundMessageService.class);
    private final PahoMqttGateway gateway = new PahoMqttGateway(configService, inboundMessageService);
    private final Logger logger = (Logger) LoggerFactory.getLogger(PahoMqttGateway.class);
    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    private Level previousLevel;

    @BeforeEach
    void captureDebugLogs() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void stopCapturingLogs() {
        logger.detachAppender(logAppender);
        logAppender.stop();
        logger.setLevel(previousLevel);
    }

    @Test
    void gatewayIsAlwaysRegisteredWithoutGlobalEnabledProperty() {
        assertThat(PahoMqttGateway.class.getAnnotation(ConditionalOnProperty.class)).isNull();
    }

    @Test
    void subscriptionQosMatchesProtocolTable() {
        Map<String, Integer> qosByTopic = Arrays.stream(PahoMqttGateway.subscriptionSpecs("线架系统", 1))
            .collect(Collectors.toMap(PahoMqttGateway.SubscriptionSpec::topic, PahoMqttGateway.SubscriptionSpec::qos));

        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/status")).isZero();
        assertThat(qosByTopic.get("线架系统/+/env/+/sensor")).isZero();
        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/event")).isEqualTo(1);
        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/alarm")).isEqualTo(1);
    }

    @Test
    void outboundDebugLogContainsCompletePayload() throws Exception {
        MqttClient client = mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        ReflectionTestUtils.setField(gateway, "client", client);
        String topic = "线架系统/CUST_001/dtu/DTU_001/control";
        String payload = """
            {"msg_id":"CMD-001","dtu_id":"DTU_001","type":"CONTROL","payload":{"command":"QUERY_DTU_STATUS"}}
            """.trim();

        gateway.publish(topic, payload, 1, false);

        ArgumentCaptor<MqttMessage> messageCaptor = ArgumentCaptor.forClass(MqttMessage.class);
        verify(client).publish(eq(topic), messageCaptor.capture());
        assertThat(new String(messageCaptor.getValue().getPayload(), StandardCharsets.UTF_8)).isEqualTo(payload);
        assertThat(debugMessages())
            .anyMatch(message -> message.contains("MQTT outbound publish requested")
                && message.contains(topic)
                && message.contains(payload))
            .anyMatch(message -> message.contains("MQTT outbound publish accepted")
                && message.contains(topic));
    }

    @Test
    void inboundDebugLogContainsCompletePayloadAndProcessingResult() {
        String topic = "线架系统/CUST_001/dtu/DTU_001/register";
        String payload = """
            {"msg_id":"REG-001","dtu_id":"DTU_001","type":"REGISTER","payload":{"firmware_version":"v1.2.3"}}
            """.trim();
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        when(inboundMessageService.receive(topic, payload, 1, false, false)).thenReturn(Map.of(
            "msgId", "REG-001",
            "kind", "DTU_REGISTER",
            "duplicate", false
        ));

        gateway.handleMessage(topic, message);

        verify(inboundMessageService).receive(topic, payload, 1, false, false);
        assertThat(debugMessages())
            .anyMatch(log -> log.contains("MQTT inbound message received")
                && log.contains(topic)
                && log.contains(payload))
            .anyMatch(log -> log.contains("MQTT inbound message processed")
                && log.contains("msgId=REG-001")
                && log.contains("kind=DTU_REGISTER")
                && log.contains("duplicate=false"));
    }

    private List<String> debugMessages() {
        return logAppender.list.stream()
            .filter(event -> event.getLevel() == Level.DEBUG)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }
}
