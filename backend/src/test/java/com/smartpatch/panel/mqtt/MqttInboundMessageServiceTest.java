package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MqttInboundMessageServiceTest {

    private final MqttInboundMessageStore store = mock(MqttInboundMessageStore.class);
    private final MqttMessageProcessor processor = mock(MqttMessageProcessor.class);
    private final MqttInboundMessageService service = new MqttInboundMessageService(store, processor);

    @Test
    void keepsUnknownDtuMessageWaitingForRegister() {
        String topic = "线架系统/CUST_001/env/DTU_001/sensor";
        String payload = "{\"msg_id\":\"ENV-1\"}";
        UnknownDtuException error = new UnknownDtuException("CUST_001", "DTU_001");
        when(store.capture(topic, payload, 0, false, false)).thenReturn(11L);
        when(processor.process(topic, payload)).thenThrow(error);

        Map<String, Object> result = service.receive(topic, payload, 0, false, false);

        assertThat(result.get("waitingForDtu")).isEqualTo(true);
        assertThat(result.get("customerId")).isEqualTo("CUST_001");
        assertThat(result.get("dtuId")).isEqualTo("DTU_001");
        verify(store).markWaiting(11L, error);
    }

    @Test
    void replaysWaitingMessagesAfterExactRegisterIdentitySucceeds() {
        String registerTopic = "线架系统/CUST_001/dtu/DTU_001/register";
        String registerPayload = "{\"msg_id\":\"REG-1\"}";
        String statusTopic = "线架系统/CUST_001/dtu/DTU_001/status";
        String statusPayload = "{\"msg_id\":\"STATUS-1\"}";
        when(store.capture(registerTopic, registerPayload, 1, false, false)).thenReturn(12L);
        when(processor.process(registerTopic, registerPayload)).thenReturn(Map.of(
            "duplicate", false,
            "msgId", "REG-1",
            "kind", "DTU_REGISTER",
            "customerId", "CUST_001",
            "dtuId", "DTU_001"
        ));
        when(store.findWaiting("CUST_001", "DTU_001", 500)).thenReturn(List.of(
            new MqttInboundMessageStore.PendingMessage(11L, statusTopic, statusPayload, 1, false, false)
        ));
        when(processor.process(statusTopic, statusPayload)).thenReturn(Map.of(
            "duplicate", false,
            "msgId", "STATUS-1",
            "kind", "DTU_STATUS",
            "customerId", "CUST_001",
            "dtuId", "DTU_001"
        ));

        service.receive(registerTopic, registerPayload, 1, false, false);

        verify(store).markProcessed(12L, Map.of(
            "duplicate", false,
            "msgId", "REG-1",
            "kind", "DTU_REGISTER",
            "customerId", "CUST_001",
            "dtuId", "DTU_001"
        ));
        verify(store).markRetrying(11L);
        verify(store).markProcessed(11L, Map.of(
            "duplicate", false,
            "msgId", "STATUS-1",
            "kind", "DTU_STATUS",
            "customerId", "CUST_001",
            "dtuId", "DTU_001"
        ));
    }

    @Test
    void retainsRawMessageAndMarksProtocolFailure() {
        String topic = "线架系统/CUST_001/dtu/DTU_001/status";
        String payload = "not-json";
        MqttProtocolException error = new MqttProtocolException("Invalid MQTT JSON payload");
        when(store.capture(topic, payload, 1, false, false)).thenReturn(13L);
        when(processor.process(topic, payload)).thenThrow(error);

        assertThatThrownBy(() -> service.receive(topic, payload, 1, false, false))
            .isSameAs(error);

        verify(store).markFailed(13L, error);
    }

    @Test
    void duplicateRegisterStillChecksForMessagesLeftWaiting() {
        String topic = "线架系统/CUST_001/dtu/DTU_001/register";
        String payload = "{\"msg_id\":\"REG-1\"}";
        when(store.capture(topic, payload, 1, false, true)).thenReturn(14L);
        when(processor.process(topic, payload)).thenReturn(Map.of(
            "duplicate", true,
            "msgId", "REG-1",
            "kind", "DTU_REGISTER",
            "customerId", "CUST_001",
            "dtuId", "DTU_001"
        ));
        when(store.findWaiting("CUST_001", "DTU_001", 500)).thenReturn(List.of());

        service.receive(topic, payload, 1, false, true);

        verify(store).findWaiting("CUST_001", "DTU_001", 500);
    }
}
