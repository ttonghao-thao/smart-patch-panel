package com.smartpatch.panel.rack;

public record PortStatusView(
    Long portId,
    Long plannedLinkId,
    Long plannedPeerId,
    PortLinkState state,
    String reasonCode,
    Rfid rfid
) {
    public record Rfid(String uid, String expectedUid, Long sampledAt, String warning,
                       String abnormalReason, PortLinkState displayStatus, String physicalStatus, boolean evidenceFresh,
                       String pendingUid, String appliedUid, String syncStatus, String complianceStatus,
                       String alarmType, Long controllingDtuId) {}

    public PortStatusView(Long portId, Long plannedLinkId, Long plannedPeerId, PortLinkState state, String reasonCode) {
        this(portId, plannedLinkId, plannedPeerId, state, reasonCode, null);
    }
}
