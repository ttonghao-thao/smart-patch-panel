package com.smartpatch.panel.rack;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class RackEventPublisher {

    private final RackEventWebSocketHandler handler;
    private final ObjectMapper objectMapper;

    public void publishAfterCommit(Long rackId, String type, Object data) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish(rackId, type, data);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(rackId, type, data);
            }
        });
    }

    public void publish(Long rackId, String type, Object data) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", type);
        message.put("rackId", rackId);
        message.put("occurredAt", LocalDateTime.now());
        message.put("data", data);
        try {
            handler.broadcastToRack(rackId, objectMapper.writeValueAsString(message));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize rack event", exception);
        }
    }
}

