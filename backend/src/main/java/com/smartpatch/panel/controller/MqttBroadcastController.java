package com.smartpatch.panel.controller;

import com.smartpatch.panel.mqtt.MqttBroadcastService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
    private final NmsCommandDispatchService commandDispatchService;
    private final ObjectMapper objectMapper;

    @PostMapping("/discover")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> discover(@RequestBody(required = false) Map<String, Object> payload) {
        Object customerId = payload == null ? null : payload.get("customerId");
        if (customerId == null && payload != null) {
            customerId = payload.get("customer_id");
        }
        return broadcastService.discover(customerId == null ? null : String.valueOf(customerId));
    }

    @GetMapping("/discover/{requestId}")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> discoveryStatus(@PathVariable String requestId) {
        return broadcastService.discoveryStatus(requestId);
    }

    @PostMapping("/config")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> config(@RequestBody(required = false) Map<String, Object> payload) {
        return broadcastService.config(payload);
    }

    @GetMapping("/config/{messageId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> configStatus(@PathVariable String messageId) {
        return broadcastService.configStatus(messageId);
    }

    @PostMapping("/config/dtus/{dtuId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> validateConfigOnDtu(@PathVariable Long dtuId, @RequestBody Map<String, Object> payload) {
        ObjectNode params = objectMapper.valueToTree(payload == null ? Map.of() : payload);
        return commandDispatchService.dispatchDtuCommand(dtuId, "APPLY_DTU_CONFIG", "dtu", params, "operator");
    }
}
