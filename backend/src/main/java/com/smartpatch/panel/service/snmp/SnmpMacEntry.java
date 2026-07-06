package com.smartpatch.panel.service.snmp;

public record SnmpMacEntry(
    Integer ifIndex,
    String macAddress,
    Integer vlanId
) {
}
