package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.ControlInterfaceTestService;
import com.smartpatch.panel.service.ControlInterfaceTestService.CommandRequest;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class ControlInterfaceTestControllerTest {

    private final ControlInterfaceTestService service = org.mockito.Mockito.mock(ControlInterfaceTestService.class);
    private final ControlInterfaceTestController controller = new ControlInterfaceTestController(service);

    @Test
    void delegatesCommandWithAuthenticatedOperatorName() {
        CommandRequest request = new CommandRequest(
            8L,
            "QUERY_DTU_STATUS",
            "dtu",
            new ObjectMapper().createObjectNode()
        );
        Principal principal = () -> "operator-a";
        when(service.execute(request, "operator-a")).thenReturn(Map.of("commandNo", "NMS-001"));

        Map<String, Object> result = controller.execute(request, principal);

        assertThat(result.get("commandNo")).isEqualTo("NMS-001");
        verify(service).execute(request, "operator-a");
    }

    @Test
    void protectsAllControlTestEndpointsWithOperationsRoles() {
        PreAuthorize permission = ControlInterfaceTestController.class.getAnnotation(PreAuthorize.class);

        assertThat(permission).isNotNull();
        assertThat(permission.value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
    }

    @Test
    void commandStatusDelegatesToService() {
        when(service.commandStatusWithResponses(8L)).thenReturn(Map.of("commandId", 8L, "status", "success", "terminal", true));

        Map<String, Object> result = controller.commandStatus(8L);

        assertThat(result.get("commandId")).isEqualTo(8L);
        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("terminal")).isEqualTo(true);
        verify(service).commandStatusWithResponses(8L);
    }
}
