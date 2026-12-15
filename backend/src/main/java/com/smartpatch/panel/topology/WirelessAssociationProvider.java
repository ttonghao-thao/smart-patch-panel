package com.smartpatch.panel.topology;

import java.time.Instant;
import java.util.List;

/** Only confirmed AP uplinks and station associations from a local collector snapshot. */
public interface WirelessAssociationProvider {
    record Station(String mac, String ip, String deviceType) {}
    record Association(String apIdentity, String name,
                       Instant observedAt, Instant expiresAt, List<Station> stations) {}
    List<Association> snapshot();
    default String status() { return "READY"; }
}
