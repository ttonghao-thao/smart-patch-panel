package com.smartpatch.panel.security;

import java.io.IOException;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

public record AccountChanged(String username) {
    public boolean disconnect(WebSocketSession session) {
        if (session.getPrincipal() == null || !username.equals(session.getPrincipal().getName())) return false;
        try {
            session.close(CloseStatus.POLICY_VIOLATION);
        } catch (IOException | IllegalStateException ignored) {
            // Remove the subscription even when the transport has already closed.
        }
        return true;
    }
}
