package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class HealthControllerTest {

    @Test
    void healthReturnsBuildVersion() {
        HealthController controller = new HealthController("build-626");

        Map<String, String> health = controller.health();

        assertEquals("UP", health.get("status"));
        assertEquals("build-626", health.get("buildVersion"));
    }
}
