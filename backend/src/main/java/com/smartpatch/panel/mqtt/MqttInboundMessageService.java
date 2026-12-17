package com.smartpatch.panel.mqtt;

import com.smartpatch.panel.common.FailureDetails;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class MqttInboundMessageService {

    private static final int REPLAY_BATCH_SIZE = 500;

    private final MqttInboundMessageStore store;
    private final MqttMessageProcessor processor;

    public Map<String, Object> receive(
        String topic,
        String rawPayload,
        int qos,
        boolean retained,
        boolean duplicate
    ) {
        long inboxId = store.capture(topic, rawPayload, qos, retained, duplicate);
        Map<String, Object> result = processCaptured(inboxId, topic, rawPayload);
        if ("DTU_REGISTER".equals(result.get("kind"))) {
            replayWaiting(String.valueOf(result.get("customerId")), String.valueOf(result.get("dtuId")));
        }
        return result;
    }

    private Map<String, Object> processCaptured(long inboxId, String topic, String rawPayload) {
        try {
            Map<String, Object> result = processor.process(topic, rawPayload);
            store.markProcessed(inboxId, result);
            return result;
        } catch (UnknownDtuException error) {
            store.markWaiting(inboxId, error);
            log.warn(
                "MQTT inbound message waiting for DTU registration inboxId={} customerId={} dtuId={} topic={}",
                inboxId,
                error.customerId(),
                error.dtuId(),
                topic
            );
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("inboxId", inboxId);
            result.put("customerId", error.customerId());
            result.put("dtuId", error.dtuId());
            result.put("kind", "WAITING_DTU");
            result.put("duplicate", false);
            result.put("waitingForDtu", true);
            return result;
        } catch (RuntimeException error) {
            log.error("MQTT inbound processing failed inboxId={} exception={}", inboxId, FailureDetails.describe(error));
            store.markFailed(inboxId, error);
            throw error;
        }
    }

    private void replayWaiting(String customerId, String dtuId) {
        boolean continueReplaying = true;
        while (continueReplaying) {
            var waiting = store.findWaiting(customerId, dtuId, REPLAY_BATCH_SIZE);
            if (waiting.isEmpty()) {
                return;
            }
            for (MqttInboundMessageStore.PendingMessage pending : waiting) {
                store.markRetrying(pending.id());
                try {
                    Map<String, Object> result = processCaptured(pending.id(), pending.topic(), pending.rawPayload());
                    if (Boolean.TRUE.equals(result.get("waitingForDtu"))) {
                        continueReplaying = false;
                        break;
                    }
                } catch (RuntimeException error) {
                    log.error(
                        "Failed to replay MQTT inbound message inboxId={} customerId={} dtuId={} topic={} exception={}",
                        pending.id(),
                        customerId,
                        dtuId,
                        pending.topic(),
                        FailureDetails.describe(error)
                    );
                }
            }
            if (waiting.size() < REPLAY_BATCH_SIZE) {
                return;
            }
        }
    }
}
