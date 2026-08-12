package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.controller.PortOverviewController.LedRequest;
import com.smartpatch.panel.service.PortOverviewService;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class PortOverviewControllerTest {

    private final PortOverviewService service = org.mockito.Mockito.mock(PortOverviewService.class);
    private final PortOverviewController controller = new PortOverviewController(service);

    @Test
    void overviewIsAuthenticatedAndLedUsesOperationsRole() throws Exception {
        PreAuthorize readPermission = PortOverviewController.class.getAnnotation(PreAuthorize.class);
        Method led = PortOverviewController.class.getMethod("setLed", Long.class, LedRequest.class, Principal.class);
        Method commandStatus = PortOverviewController.class.getMethod("commandStatus", Long.class);

        assertThat(readPermission.value()).isEqualTo("isAuthenticated()");
        assertThat(led.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
        assertThat(commandStatus.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
    }

    @Test
    void ledDelegatesConcretePortAndPrincipal() {
        Principal principal = () -> "operator-a";
        when(service.setLed(11L, "BLINK_BLUE", principal)).thenReturn(Map.of("commandId", 9L));

        Map<String, Object> result = controller.setLed(11L, new LedRequest("BLINK_BLUE"), principal);

        assertThat(result.get("commandId")).isEqualTo(9L);
        verify(service).setLed(11L, "BLINK_BLUE", principal);
    }

    @Test
    void deviceSnapshotDelegatesConcreteDeviceIdentity() {
        when(service.device(21L)).thenReturn(Map.of("device", Map.of("deviceDbId", 21L)));

        Map<String, Object> result = controller.device(21L);

        assertThat(result.get("device")).isEqualTo(Map.of("deviceDbId", 21L));
        verify(service).device(21L);
    }
}
