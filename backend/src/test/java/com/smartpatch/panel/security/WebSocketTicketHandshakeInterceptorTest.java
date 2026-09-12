package com.smartpatch.panel.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.security.Principal;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

class WebSocketTicketHandshakeInterceptorTest {

    private final WebSocketTicketService service = new WebSocketTicketService(Duration.ofSeconds(30));
    private final WebSocketTicketHandshakeInterceptor interceptor = new WebSocketTicketHandshakeInterceptor(service);

    @Test
    void validTicketAttachesPrincipalAndIsConsumed() {
        String ticket = service.issue(() -> "operator-one").ticket();
        ServerHttpRequest request = request("ws://localhost/ws/alerts?ticket=" + ticket);
        Map<String, Object> attributes = new HashMap<>();

        assertTrue(interceptor.beforeHandshake(
            request,
            mock(ServerHttpResponse.class),
            mock(WebSocketHandler.class),
            attributes
        ));
        Principal principal = (Principal) attributes.get(WebSocketTicketHandshakeInterceptor.PRINCIPAL_ATTRIBUTE);
        assertEquals("operator-one", principal.getName());

        assertFalse(interceptor.beforeHandshake(
            request,
            mock(ServerHttpResponse.class),
            mock(WebSocketHandler.class),
            new HashMap<>()
        ));
    }

    @Test
    void missingTicketRejectsHandshake() {
        assertFalse(interceptor.beforeHandshake(
            request("ws://localhost/ws/alerts"),
            mock(ServerHttpResponse.class),
            mock(WebSocketHandler.class),
            new HashMap<>()
        ));
    }

    private ServerHttpRequest request(String uri) {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(URI.create(uri));
        return request;
    }
}
