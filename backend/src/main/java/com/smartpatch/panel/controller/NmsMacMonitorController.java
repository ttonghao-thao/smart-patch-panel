package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsMacMonitoringService;
import java.security.Principal;
import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/nms-mac")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsMacMonitorController {

    private final NmsMacMonitoringService macMonitoringService;

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return macMonitoringService.dashboard();
    }

    @PostMapping("/analyze")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> analyze(Principal principal) {
        return macMonitoringService.analyzeRecentSnapshots(principal == null ? "system" : principal.getName());
    }

    @GetMapping("/timeline")
    public Map<String, Object> timeline(
        @RequestParam(required = false) String mac,
        @RequestParam(required = false) String eventType,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long switchId,
        @RequestParam(required = false) Long devicePortId,
        @RequestParam(required = false) LocalDate from,
        @RequestParam(required = false) LocalDate to,
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(required = false) Integer size,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return macMonitoringService.pageEvents(mac, eventType, status, switchId, devicePortId, from, to, current, size == null ? limit : size);
    }

    @PostMapping("/events/{eventId}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> closeEvent(@PathVariable Long eventId, Principal principal) {
        return macMonitoringService.closeEvent(eventId, principal == null ? "system" : principal.getName());
    }

    @GetMapping("/events/{id}")
    public Map<String, Object> event(@PathVariable Long id) {
        return macMonitoringService.event(id);
    }

    @GetMapping("/terminal")
    public Map<String, Object> terminal(@RequestParam String mac, @RequestParam(defaultValue = "1") int current,
                                         @RequestParam(defaultValue = "20") int size) {
        return macMonitoringService.terminal(mac, current, size);
    }

    @GetMapping("/policies")
    public Map<String, Object> policies(
        @RequestParam(defaultValue = "100") int limit, @RequestParam(defaultValue = "1") int current,
        @RequestParam(required = false) Integer size, @RequestParam(required = false) Long switchId,
        @RequestParam(required = false) Long deviceId, @RequestParam(required = false) String role, @RequestParam(required = false) String status
    ) {
        return macMonitoringService.pagePolicies(current, size == null ? limit : size, switchId, deviceId, role, status);
    }

    @PostMapping("/policies/{id}/status")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> policyStatus(@PathVariable Long id, @RequestBody Map<String, String> request, Principal principal) {
        return macMonitoringService.setPolicyStatus(id, request.get("status"), principal.getName());
    }

    @PostMapping("/policies")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> upsertPolicy(@RequestBody Map<String, Object> request, Principal principal) {
        return macMonitoringService.upsertPolicy(request, principal == null ? "system" : principal.getName());
    }
}
