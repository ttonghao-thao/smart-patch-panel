package com.smartpatch.panel.security;

import java.security.Principal;
import java.util.Map;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

@Component
public class AuthenticatedWebSocketHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected Principal determineUser(
        ServerHttpRequest request,
        WebSocketHandler wsHandler,
        Map<String, Object> attributes
    ) {
        Object principal = attributes.get(WebSocketTicketHandshakeInterceptor.PRINCIPAL_ATTRIBUTE);
        return principal instanceof Principal authenticated ? authenticated : null;
    }
}
