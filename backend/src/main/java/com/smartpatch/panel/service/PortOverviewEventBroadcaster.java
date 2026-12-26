package com.smartpatch.panel.service;

import org.springframework.context.event.EventListener;
import com.smartpatch.panel.security.AccountChanged;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
@Slf4j
public class PortOverviewEventBroadcaster {

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    @Value("${app.port-overview.realtime-timeout:30m}")
    private Duration realtimeTimeout = Duration.ofMinutes(30);

    public SseEmitter connect(String username) {
        String connectionId = username + "\0" + UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(realtimeTimeout.toMillis());
        emitters.put(connectionId, emitter);
        emitter.onCompletion(() -> emitters.remove(connectionId));
        emitter.onTimeout(() -> {
            emitters.remove(connectionId);
            emitter.complete();
        });
        emitter.onError(error -> emitters.remove(connectionId));
        send(connectionId, emitter, "connected", Map.of(
            "type", "CONNECTED",
            "occurredAt", Instant.now().toString(),
            "username", username == null ? "authenticated" : username
        ));
        return emitter;
    }

    public void broadcast(Map<String, Object> data) {
        emitters.forEach((connectionId, emitter) -> send(connectionId, emitter, "port-overview", data));
    }

    @Scheduled(fixedDelayString = "${app.port-overview.realtime-heartbeat-ms:15000}")
    void heartbeat() {
        Map<String, Object> data = Map.of("occurredAt", Instant.now().toString());
        emitters.forEach((connectionId, emitter) -> send(connectionId, emitter, "heartbeat", data));
    }

    int connectionCount() {
        return emitters.size();
    }

    private void send(String connectionId, SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event()
                .id(String.valueOf(sequence.incrementAndGet()))
                .name(eventName)
                .data(data));
        } catch (IOException | IllegalStateException error) {
            emitters.remove(connectionId);
            // The servlet container owns async error completion after a client disconnects.
            // Calling completeWithError here causes a second dispatch after the response is
            // already committed and can be rejected by Spring Security.
            log.debug("Port overview SSE connection closed while sending: {}", connectionId);
        }
    }

    @EventListener
    public void revoke(AccountChanged change) {
        emitters.forEach((id, emitter) -> {
            if (id.startsWith(change.username() + "\0") && emitters.remove(id, emitter)) emitter.complete();
        });
    }
}
