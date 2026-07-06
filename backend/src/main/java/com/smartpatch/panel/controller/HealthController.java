package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final String buildVersion;

    public HealthController(@Value("${app.build-version:local}") String buildVersion) {
        this.buildVersion = buildVersion;
    }

    @GetMapping
    public Map<String, String> health() {
        return Map.of("status", "UP", "buildVersion", buildVersion);
    }
}
