package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.PortOverviewEventBroadcaster;
import java.security.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class PortOverviewRealtimeControllerTest {

    private final PortOverviewEventBroadcaster broadcaster = org.mockito.Mockito.mock(PortOverviewEventBroadcaster.class);
    private final PortOverviewRealtimeController controller = new PortOverviewRealtimeController(broadcaster);

    @Test
    void streamRequiresAuthenticationAndDisablesProxyBuffering() {
        Principal principal = () -> "admin";
        SseEmitter emitter = new SseEmitter();
        when(broadcaster.connect("admin")).thenReturn(emitter);

        ResponseEntity<SseEmitter> response = controller.events(principal);

        assertThat(PortOverviewRealtimeController.class.getAnnotation(PreAuthorize.class).value())
            .isEqualTo("isAuthenticated()");
        assertThat(response.getHeaders().getFirst("X-Accel-Buffering")).isEqualTo("no");
        assertThat(response.getBody()).isSameAs(emitter);
        verify(broadcaster).connect("admin");
    }
}
