package com.smartpatch.panel.controller;

import com.smartpatch.panel.rack.LinkDiscoveryAdapter;
import com.smartpatch.panel.rack.MockLinkDiscoveryAdapter;
import com.smartpatch.panel.rack.PortLinkStatusService;
import com.smartpatch.panel.rack.PortTopologyService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    private final MockLinkDiscoveryAdapter mockAdapter;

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
            String.valueOf(payload.getOrDefault("label", payload.getOrDefault("link_label", "")))
        );
    }

    @GetMapping("/available-info-points")
    public List<Map<String, Object>> availableInfoPoints(
        @PathVariable Long rackId,
        @RequestParam Long panelPortId,
        @RequestParam Long floorId,
        @RequestParam(required = false) Long roomId
    ) {
        return topologyService.availableInfoPoints(rackId, panelPortId, floorId, roomId);
    }

    @DeleteMapping("/planned-links/{linkId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deletePlannedLink(@PathVariable Long rackId, @PathVariable Long linkId) {
        topologyService.deletePlannedLink(rackId, linkId);
        return Map.of("deleted", true, "id", linkId);
    }

    @GetMapping("/actual-links")
    public List<Map<String, Object>> actualLinks(@PathVariable Long rackId) {
        return topologyService.actualLinks(rackId);
    }

    @GetMapping("/port-statuses")
    public Object portStatuses(@PathVariable Long rackId) {
        return statusService.statusesForRack(rackId);
    }

    @PostMapping("/demo/events")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> mockEvent(@PathVariable Long rackId, @RequestBody Map<String, Object> payload) {
        LinkDiscoveryAdapter.DiscoveryEvent event = mockAdapter.normalize(rackId, payload);
        return topologyService.applyDiscoveryEvent(event);
    }

    private Long number(Map<String, Object> payload, String camel, String snake) {
        Object value = payload.containsKey(camel) ? payload.get(camel) : payload.get(snake);
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }
}
