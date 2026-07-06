package com.smartpatch.panel.service.snmp;

public record NmsSnmpTarget(
    Long switchId,
    String host,
    String version,
    String community
) {
}
