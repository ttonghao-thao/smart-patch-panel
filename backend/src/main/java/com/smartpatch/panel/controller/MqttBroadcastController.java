package com.smartpatch.panel.controller;

import com.smartpatch.panel.mqtt.MqttBroadcastService;
import com.smartpatch.panel.service.DtuConfigTaskService;
import java.util.UUID;
import org.springframework.web.bind.annotation.RequestHeader;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mqtt/broadcast")
@RequiredArgsConstructor
public class MqttBroadcastController {

    private final MqttBroadcastService broadcastService;
    private final DtuConfigTaskService tasks;

    @PostMapping("/discover")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> discover(@RequestBody(required = false) Map<String, Object> payload) {
        Object customerId = payload == null ? null : payload.get("customerId");
        if (customerId == null && payload != null) {
            customerId = payload.get("customer_id");
        }
        return broadcastService.discover(customerId == null ? null : String.valueOf(customerId));
    }

    @GetMapping("/discover/{requestId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> discoveryStatus(@PathVariable String requestId) {
        return broadcastService.discoveryStatus(requestId);
    }

    @PostMapping("/config")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> config(@RequestBody(required = false) Map<String, Object> payload, Principal principal,
                                      @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return tasks.createLegacy(payload, principal == null ? "unknown" : principal.getName(), key == null ? UUID.randomUUID() : key);
    }

    @GetMapping("/config/{messageId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> configStatus(@PathVariable String messageId) {
        return broadcastService.configStatus(messageId);
    }

    @GetMapping("/config/options")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> configOptions() {
        return broadcastService.configOptions();
    }
}
