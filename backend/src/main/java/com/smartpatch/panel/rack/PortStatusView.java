package com.smartpatch.panel.rack;

public record PortStatusView(
    Long portId,
    Long plannedLinkId,
    Long plannedPeerId,
    PortLinkState state,
    String reasonCode
) {
}
