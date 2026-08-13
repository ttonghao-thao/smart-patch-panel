package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mqtt.MqttBroadcastService;
import com.smartpatch.panel.mqtt.MqttBroadcastConfigTaskService;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class MqttBroadcastControllerTest {

    private final MqttBroadcastService broadcastService = mock(MqttBroadcastService.class);
    private final MqttBroadcastConfigTaskService broadcastConfigTaskService = mock(MqttBroadcastConfigTaskService.class);
    private final MqttBroadcastController controller = new MqttBroadcastController(broadcastService, broadcastConfigTaskService);

    @Test
    void returnsPersistedDiscoveryOutcome() {
        when(broadcastService.discoveryStatus("BCAST-1")).thenReturn(Map.of(
            "requestId", "BCAST-1",
            "status", "RESPONDED",
            "responseCount", 2
        ));

        Map<String, Object> result = controller.discoveryStatus("BCAST-1");

        assertThat(result.get("status")).isEqualTo("RESPONDED");
        assertThat(result.get("responseCount")).isEqualTo(2);
        verify(broadcastService).discoveryStatus("BCAST-1");
    }

    @Test
    void discoveryStatusKeepsOperatorPermissionGuard() throws Exception {
        Method method = MqttBroadcastController.class.getMethod("discoveryStatus", String.class);
        PreAuthorize permission = method.getAnnotation(PreAuthorize.class);

        assertThat(permission).isNotNull();
        assertThat(permission.value()).contains("ADMIN", "OPERATOR");
    }
}
