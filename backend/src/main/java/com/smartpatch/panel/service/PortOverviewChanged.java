package com.smartpatch.panel.service;

import java.util.List;

/**
 * Lightweight invalidation event for the port-overview read model. The event
 * intentionally carries only identities; clients reload authoritative state
 * from the authenticated REST endpoints after the surrounding transaction
 * commits.
 */
public record PortOverviewChanged(
    String type,
    Long deviceId,
    Long dtuId,
    String panelId,
    List<Integer> portIds,
    Long plannedLinkId,
    Long sourceTimestamp
) {
    public PortOverviewChanged {
        portIds = portIds == null ? List.of() : List.copyOf(portIds);
    }

    public static PortOverviewChanged dtu(String type, Long dtuId, Long sourceTimestamp) {
        return new PortOverviewChanged(type, null, dtuId, null, List.of(), null, sourceTimestamp);
    }

    public static PortOverviewChanged panel(
        String type,
        Long dtuId,
        String panelId,
        List<Integer> portIds,
        Long sourceTimestamp
    ) {
        return new PortOverviewChanged(type, null, dtuId, panelId, portIds, null, sourceTimestamp);
    }

    public static PortOverviewChanged link(String type, Long plannedLinkId) {
        return new PortOverviewChanged(type, null, null, null, List.of(), plannedLinkId, null);
    }
}
