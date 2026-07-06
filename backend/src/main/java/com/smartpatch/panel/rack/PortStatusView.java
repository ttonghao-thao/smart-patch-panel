package com.smartpatch.panel.rack;

public record PortStatusView(
    Long portId,
    Long plannedPeerId,
    Long actualPeerId,
    boolean adapterOnline,
    PortLinkState state
) {
}

