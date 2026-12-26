package com.smartpatch.panel.config;

import static org.junit.jupiter.api.Assertions.*;

import com.smartpatch.panel.controller.PortOverviewRealtimeController;
import jakarta.servlet.DispatcherType;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

class PortOverviewSseDisconnectExceptionResolverTest {
    @Test
    void handlesOnlyCommittedStreamDisconnectsOnRedispatch() throws Exception {
        var resolver = new PortOverviewSseDisconnectExceptionResolver();
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(new PortOverviewRealtimeController(null), "events", java.security.Principal.class);
        var error = new IOException("Broken pipe");
        request.setDispatcherType(DispatcherType.ASYNC);
        assertNull(resolver.resolveException(request, response, handler, error));
        response.setCommitted(true);
        assertTrue(resolver.resolveException(request, response, handler, error).isEmpty());
        assertTrue(resolver.resolveException(request, response, handler, new IOException("Connection reset")).isEmpty());
        assertNull(resolver.resolveException(request, response, null, error));
        assertNull(resolver.resolveException(request, response, handler, new IOException("serialization failed")));
        assertNull(resolver.resolveException(request, response, handler, new IllegalStateException("Broken pipe")));
        request.setDispatcherType(DispatcherType.REQUEST);
        assertNull(resolver.resolveException(request, response, handler, error));
        assertEquals(0, response.getContentAsByteArray().length);
    }
}
