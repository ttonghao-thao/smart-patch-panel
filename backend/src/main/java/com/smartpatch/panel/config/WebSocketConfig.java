package com.smartpatch.panel.config;

import com.smartpatch.panel.phase2.AlertWebSocketHandler;
import com.smartpatch.panel.rack.RackEventWebSocketHandler;
import com.smartpatch.panel.security.AuthenticatedWebSocketHandshakeHandler;
import com.smartpatch.panel.security.WebSocketTicketHandshakeInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final AlertWebSocketHandler alertWebSocketHandler;
    private final RackEventWebSocketHandler rackEventWebSocketHandler;
    private final SecurityProperties securityProperties;
    private final WebSocketTicketHandshakeInterceptor ticketInterceptor;
    private final AuthenticatedWebSocketHandshakeHandler handshakeHandler;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(alertWebSocketHandler, "/ws/alerts")
            .addInterceptors(ticketInterceptor)
            .setHandshakeHandler(handshakeHandler)
            .setAllowedOrigins(allowedOrigins());
        registry.addHandler(rackEventWebSocketHandler, "/ws/racks")
            .addInterceptors(ticketInterceptor)
            .setHandshakeHandler(handshakeHandler)
            .setAllowedOrigins(allowedOrigins());
    }

    String[] allowedOrigins() {
        return securityProperties.getCors().getAllowedOrigins().toArray(String[]::new);
    }
}
