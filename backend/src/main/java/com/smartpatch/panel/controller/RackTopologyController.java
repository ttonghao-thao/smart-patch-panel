package com.smartpatch.panel.controller;

import com.smartpatch.panel.rack.PortLinkStatusService;
import com.smartpatch.panel.rack.PortTopologyService;
import com.smartpatch.panel.rack.PlannedLinkVerificationWorker;
import com.smartpatch.panel.service.NmsMappingSyncService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import java.security.Principal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/racks/{rackId}")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RackTopologyController {

    private final PortTopologyService topologyService;
    private final PortLinkStatusService statusService;
    private final PlannedLinkVerificationWorker verificationService;
    private final NmsMappingSyncService mappingSyncService;

    @ExceptionHandler(PortTopologyService.PlanningValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> planningValidation(PortTopologyService.PlanningValidationException failure) {
        return Map.of("message", failure.getReason());
    }

    @GetMapping("/planned-links")
    public List<Map<String, Object>> plannedLinks(@PathVariable Long rackId) {
        return topologyService.plannedLinks(rackId);
    }

    @PostMapping("/planned-links")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> createPlannedLink(
        @PathVariable Long rackId,
        @RequestBody Map<String, Object> payload
    ) {
        return topologyService.createPlannedLink(
            rackId,
            number(payload, "portAId", "port_a_id"),
            number(payload, "portBId", "port_b_id"),
            number(payload, "infoPointId", "info_point_id"),
            String.valueOf(payload.getOrDefault("label", payload.getOrDefault("link_label", ""))),
            routeDevice(payload)
        );
    }

    @PostMapping("/planned-links/precheck")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> precheckPlannedLink(
        @PathVariable Long rackId,
        @RequestBody Map<String, Object> payload
    ) {
        return topologyService.precheckManualLink(
            rackId,
            number(payload, "portAId", "port_a_id"),
            number(payload, "portBId", "port_b_id"), routeDevice(payload)
        );
    }

    @PutMapping("/planned-links/{linkId}/info-point")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> updatePlannedLinkInfoPoint(
        @PathVariable Long rackId,
        @PathVariable Long linkId,
        @RequestBody Map<String, Object> payload,
        Principal principal
    ) {
        return topologyService.updateManualInfoPoint(
            rackId,
            linkId,
            number(payload, "infoPointId", "info_point_id"),
            principal == null ? "system" : principal.getName(),
            traceId(payload), number(payload, "expectedVersion", "expected_version"),
            payload.containsKey("routeDeviceId") || payload.containsKey("route_device_id"), routeDevice(payload)
        );
    }

    @PatchMapping("/planned-links/{linkId}/endpoint")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> movePlannedLinkEndpoint(
        @PathVariable Long rackId,
        @PathVariable Long linkId,
        @RequestBody Map<String, Object> payload,
        Principal principal
    ) {
        return topologyService.moveManualEndpoint(
            rackId,
            linkId,
            String.valueOf(payload.getOrDefault("movingEnd", payload.getOrDefault("moving_end", ""))),
            number(payload, "targetPortId", "target_port_id"),
            number(payload, "expectedVersion", "expected_version"),
            principal == null ? "system" : principal.getName(),
            traceId(payload)
        );
    }

    @GetMapping("/available-info-points")
    public List<Map<String, Object>> availableInfoPoints(
        @PathVariable Long rackId,
        @RequestParam(required = false) Long panelPortId,
        @RequestParam(required = false) Long switchPortId,
        @RequestParam(required = false) Long floorId,
        @RequestParam(required = false) Long roomId,
        @RequestParam(required = false) Long excludeLinkId,
        @RequestParam(required = false) String keyword
    ) {
        if ((panelPortId == null) == (switchPortId == null)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "请指定一个配线架端口或直连交换机端口");
        }
        return topologyService.availableInfoPoints(rackId, switchPortId == null ? panelPortId : switchPortId,
            floorId, roomId, excludeLinkId, keyword);
    }

    @DeleteMapping("/planned-links/{linkId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deletePlannedLink(@PathVariable Long rackId, @PathVariable Long linkId,
        @RequestParam(required = false) Long expectedVersion) {
        topologyService.deletePlannedLink(rackId, linkId, expectedVersion);
        return Map.of("deleted", true, "id", linkId);
    }

    @GetMapping("/port-statuses")
    public Object portStatuses(@PathVariable Long rackId) {
        return statusService.statusesForRack(rackId);
    }

    @PostMapping("/planned-links/{linkId}/confirm-wiring")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> confirmWiring(@PathVariable Long rackId, @PathVariable Long linkId,
        @RequestBody Map<String, Object> payload, Principal principal) {
        return topologyService.confirmWiring(rackId, linkId, number(payload, "expectedVersion", "expected_version"), principal.getName());
    }

    @PostMapping("/planned-links/{linkId}/verify")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> verifyPlannedLink(@PathVariable Long rackId, @PathVariable Long linkId, Principal principal) {
        verificationService.requestForRack(rackId, linkId, principal.getName());
        return Map.of("rackId", rackId, "plannedLinkId", linkId, "state", "PENDING");
    }

    @PostMapping("/planned-links/{linkId}/mapping-sync")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> syncPlannedLinkMapping(
        @PathVariable Long rackId,
        @PathVariable Long linkId,
        @RequestBody(required = false) Map<String, Object> payload,
        Principal principal
    ) {
        Map<String, Object> request = payload == null ? Map.of() : payload;
        return mappingSyncService.syncPlannedLink(
            rackId,
            linkId,
            String.valueOf(request.getOrDefault("mode", "CURRENT")),
            request.get("jumperUid") == null ? null : String.valueOf(request.get("jumperUid")),
            principal == null ? "system" : principal.getName()
        );
    }

    @PostMapping("/mapping-sync/dtus/{dtuId}/live-preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> queryHardware(@PathVariable Long rackId, @PathVariable Long dtuId,
        @RequestParam(required=false) Long linkId, Principal principal) {
        return mappingSyncService.queryHardware(rackId, dtuId, linkId, principal.getName());
    }

    @PostMapping("/mapping-sync/dtus/{dtuId}/live-preview/confirm")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> syncAllMapping(
        @PathVariable Long rackId,
        @PathVariable Long dtuId,
        @RequestBody NmsMappingSyncService.Confirmation confirmation,
        Principal principal
    ) {
        return mappingSyncService.syncAllForRackDtu(rackId, dtuId, confirmation, principal.getName());
    }

    @GetMapping("/mapping-sync/dtus/{dtuId}/live-preview/{queryId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> previewAllMapping(
        @PathVariable Long rackId,
        @PathVariable Long dtuId,
        @PathVariable Long queryId,
        Principal principal
    ) {
        return mappingSyncService.hardwarePreview(rackId, dtuId, queryId, principal.getName());
    }

    @PostMapping("/mapping-sync/dtus/{dtuId}/all")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> restoreSavedMapping(
        @PathVariable Long rackId,
        @PathVariable Long dtuId,
        Principal principal
    ) {
        return mappingSyncService.restoreSaved(rackId, dtuId, principal == null ? "system" : principal.getName());
    }

    @GetMapping("/mapping-sync/dtus/{dtuId}/all/preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> previewSavedMapping(
        @PathVariable Long rackId,
        @PathVariable Long dtuId
    ) {
        return mappingSyncService.previewAllForRackDtu(rackId, dtuId);
    }

    @GetMapping("/mapping-sync/commands/{commandId}")
    public Map<String, Object> mappingCommandStatus(@PathVariable Long rackId, @PathVariable Long commandId) {
        return mappingSyncService.commandStatus(rackId, commandId);
    }

    private Long routeDevice(Map<String, Object> payload) {
        Object value = payload.getOrDefault("routeDeviceId", payload.get("route_device_id"));
        if (value == null) return null;
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "途经设备编号无效");
        }
    }

    private Long number(Map<String, Object> payload, String camel, String snake) {
        Object value = payload.containsKey(camel) ? payload.get(camel) : payload.get(snake);
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private String traceId(Map<String, Object> payload) {
        Object value = payload.containsKey("traceId") ? payload.get("traceId") : payload.get("trace_id");
        return value == null || String.valueOf(value).isBlank() ? UUID.randomUUID().toString() : String.valueOf(value);
    }
}
