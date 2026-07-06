package com.smartpatch.panel.rack;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class RackEventWebSocketHandlerTest {

    @Test
    void sendsRackEventOnlyToSessionsSubscribedToThatRack() throws Exception {
        RackEventWebSocketHandler handler = new RackEventWebSocketHandler();
        WebSocketSession rackOne = session("ws://localhost/ws/racks?rackId=1");
        WebSocketSession rackTwo = session("ws://localhost/ws/racks?rackId=2");
        handler.afterConnectionEstablished(rackOne);
        handler.afterConnectionEstablished(rackTwo);

        handler.broadcastToRack(1L, "{\"type\":\"PORT_STATUS_CHANGED\"}");

        verify(rackOne).sendMessage(new TextMessage("{\"type\":\"PORT_STATUS_CHANGED\"}"));
        verify(rackTwo, never()).sendMessage(new TextMessage("{\"type\":\"PORT_STATUS_CHANGED\"}"));
    }

    private WebSocketSession session(String uri) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getUri()).thenReturn(URI.create(uri));
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
