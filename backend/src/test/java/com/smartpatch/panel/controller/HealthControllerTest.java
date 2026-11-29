package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.HttpStatus;

class HealthControllerTest {

    @Test
    void healthReturnsBuildVersionAndReportsStartupReadiness() {
        ApplicationAvailabilityBean availability = new ApplicationAvailabilityBean();
        HealthController controller = new HealthController("build-626", availability);

        var starting = controller.health();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, starting.getStatusCode());
        assertEquals(Map.of("status", "DOWN", "buildVersion", "build-626"), starting.getBody());

        availability.onApplicationEvent(new AvailabilityChangeEvent<>(this, ReadinessState.ACCEPTING_TRAFFIC));
        var ready = controller.health();
        assertEquals(HttpStatus.OK, ready.getStatusCode());
        assertEquals(Map.of("status", "UP", "buildVersion", "build-626"), ready.getBody());
    }
}
