package com.smartpatch.panel.rack;

import org.springframework.context.event.EventListener;
import com.smartpatch.panel.security.AccountChanged;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class RackEventWebSocketHandler extends TextWebSocketHandler {

    private final Map<Long, Set<WebSocketSession>> rackSessions = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long rackId = rackId(session.getUri());
        if (rackId != null) {
            rackSessions.computeIfAbsent(rackId, ignored -> ConcurrentHashMap.newKeySet()).add(session);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        rackSessions.values().forEach(sessions -> sessions.remove(session));
    }

    public void broadcastToRack(Long rackId, String payload) {
        Set<WebSocketSession> sessions = rackSessions.get(rackId);
        if (sessions == null) {
            return;
        }
        sessions.removeIf(session -> !session.isOpen());
        for (WebSocketSession session : sessions) {
            try {
                session.sendMessage(new TextMessage(payload));
            } catch (IOException exception) {
                sessions.remove(session);
            }
        }
    }

    private Long rackId(URI uri) {
        if (uri == null) {
            return null;
        }
        String value = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("rackId");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    @EventListener
    public void revoke(AccountChanged change) {
        rackSessions.values().forEach(sessions -> sessions.removeIf(change::disconnect));
    }
}
