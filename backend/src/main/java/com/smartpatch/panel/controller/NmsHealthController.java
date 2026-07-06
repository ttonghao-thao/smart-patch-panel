package com.smartpatch.panel.controller;

import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/nms-health")
@RequiredArgsConstructor
public class NmsHealthController {

    private final NmsServiceHealthService healthService;

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return healthService.overview();
    }

    @GetMapping("/components")
    public List<Map<String, Object>> components() {
        return healthService.components();
    }

    @GetMapping("/scheduler-runs")
    public List<Map<String, Object>> schedulerRuns(@RequestParam(defaultValue = "50") int limit) {
        return healthService.schedulerRuns(limit);
    }
}
