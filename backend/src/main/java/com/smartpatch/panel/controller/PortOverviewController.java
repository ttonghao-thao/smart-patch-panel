package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.PortOverviewService;
import com.smartpatch.panel.service.PortOverviewService.OverviewFilter;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/port-overview")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PortOverviewController {

    private final PortOverviewService service;

    @GetMapping("/options")
    public Map<String, Object> options() {
        return service.options();
    }

    @GetMapping
    public Map<String, Object> overview(
        @RequestParam(required = false) Long buildingId,
        @RequestParam(required = false) Long floorId,
        @RequestParam(required = false) Long roomId,
        @RequestParam(required = false) Long rackId,
        @RequestParam(required = false) String deviceType,
        @RequestParam(required = false) Long modelId,
        @RequestParam(required = false) String state,
        @RequestParam(required = false) String keyword,
        @RequestParam(defaultValue = "false") boolean abnormalOnly
    ) {
        return service.overview(new OverviewFilter(
            buildingId, floorId, roomId, rackId, deviceType, modelId, state, keyword, abnormalOnly, null
        ));
    }

    @GetMapping("/devices")
    public Map<String, Object> devices(
        @RequestParam(required = false) Long buildingId,
        @RequestParam(required = false) Long floorId,
        @RequestParam(required = false) Long roomId,
        @RequestParam(required = false) Long rackId,
        @RequestParam(required = false) String deviceType,
        @RequestParam(required = false) Long modelId,
        @RequestParam(required = false) String state,
        @RequestParam(required = false) String keyword,
        @RequestParam(defaultValue = "false") boolean abnormalOnly
    ) {
        return service.navigation(new OverviewFilter(
            buildingId, floorId, roomId, rackId, deviceType, modelId, state, keyword, abnormalOnly, null
        ));
    }

    @GetMapping("/devices/{deviceId}")
    public Map<String, Object> device(@PathVariable Long deviceId) {
        return service.device(deviceId);
    }

    @GetMapping("/ports/{portId}")
    public Map<String, Object> detail(@PathVariable Long portId) {
        return service.detail(portId);
    }

    public record PurposeRequest(String purpose, String expectedVersion) {}

    @PutMapping("/ports/{portId}/purpose")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<Map<String, Object>> setPurpose(
        @PathVariable Long portId, @RequestBody PurposeRequest request, Principal principal
    ) {
        try {
            return ResponseEntity.ok(service.setSwitchPurpose(portId, request.purpose(), request.expectedVersion(), principal));
        } catch (ResponseStatusException failure) {
            if (!failure.getStatusCode().is4xxClientError() || failure.getReason() == null) throw failure;
            return ResponseEntity.status(failure.getStatusCode()).body(Map.of("message", failure.getReason()));
        }
    }

    @PostMapping("/ports/{portId}/led")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> setLed(
        @PathVariable Long portId,
        @RequestBody LedRequest request,
        Principal principal
    ) {
        return service.setLed(portId, request == null ? null : request.ledMode(), principal);
    }

    @GetMapping("/commands/{commandId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> commandStatus(@PathVariable Long commandId) {
        return service.commandStatus(commandId);
    }

    public record LedRequest(String ledMode) {
    }
}
