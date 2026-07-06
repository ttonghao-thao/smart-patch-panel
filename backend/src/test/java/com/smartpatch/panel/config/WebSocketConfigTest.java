package com.smartpatch.panel.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.Mockito.mock;

import com.smartpatch.panel.phase2.AlertWebSocketHandler;
import com.smartpatch.panel.rack.RackEventWebSocketHandler;
import java.util.List;
import org.junit.jupiter.api.Test;

class WebSocketConfigTest {

    @Test
    void usesConfiguredCorsOriginsForWebSocketOrigins() {
        SecurityProperties securityProperties = new SecurityProperties();
        SecurityProperties.Cors cors = new SecurityProperties.Cors();
        cors.setAllowedOrigins(List.of("http://console.example.test"));
        securityProperties.setCors(cors);

        WebSocketConfig config = new WebSocketConfig(
            mock(AlertWebSocketHandler.class),
            mock(RackEventWebSocketHandler.class),
            securityProperties
        );

        assertArrayEquals(new String[] {"http://console.example.test"}, config.allowedOrigins());
    }
}
