package com.smartpatch.panel.service.snmp;

public record SnmpPortSnapshot(
    Integer ifIndex,
    String ifName,
    String ifDescr,
    String adminStatus,
    String operStatus,
    Long speedMbps
) {
}
