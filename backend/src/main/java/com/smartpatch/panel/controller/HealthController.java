package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final String buildVersion;
    private final ApplicationAvailability availability;

    public HealthController(
        @Value("${app.build-version:local}") String buildVersion,
        ApplicationAvailability availability
    ) {
        this.buildVersion = buildVersion;
        this.availability = availability;
    }

    @GetMapping
    public ResponseEntity<Map<String, String>> health() {
        boolean ready = availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC;
        return ResponseEntity.status(ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("status", ready ? "UP" : "DOWN", "buildVersion", buildVersion));
    }
}
