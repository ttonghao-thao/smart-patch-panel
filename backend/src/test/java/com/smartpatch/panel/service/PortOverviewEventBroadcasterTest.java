package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class PortOverviewEventBroadcasterTest {

    @Test
    void removesDisconnectedEmitterWithoutStartingAnotherAsyncErrorDispatch() throws IOException {
        PortOverviewEventBroadcaster broadcaster = new PortOverviewEventBroadcaster();
        SseEmitter emitter = org.mockito.Mockito.mock(SseEmitter.class);
        doThrow(new IOException("client disconnected"))
            .when(emitter)
            .send(any(SseEmitter.SseEventBuilder.class));

        @SuppressWarnings("unchecked")
        Map<String, SseEmitter> emitters = (Map<String, SseEmitter>) ReflectionTestUtils
            .getField(broadcaster, "emitters");
        emitters.put("disconnected", emitter);

        broadcaster.broadcast(Map.of("type", "PORT_STATUS"));

        verify(emitter).send(any(SseEmitter.SseEventBuilder.class));
        verify(emitter, never()).completeWithError(any(Throwable.class));
        assertThat(broadcaster.connectionCount()).isZero();
    }
}
