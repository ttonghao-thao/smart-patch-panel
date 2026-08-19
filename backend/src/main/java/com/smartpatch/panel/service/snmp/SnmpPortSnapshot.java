package com.smartpatch.panel.service.snmp;

public record SnmpPortSnapshot(
    Integer ifIndex,
    String ifName,
    String ifDescr,
    Integer ifType,
    String adminStatus,
    String operStatus,
    Long speedMbps
) {
}
