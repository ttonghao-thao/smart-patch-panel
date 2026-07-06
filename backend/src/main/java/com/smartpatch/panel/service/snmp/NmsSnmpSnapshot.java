package com.smartpatch.panel.service.snmp;

import java.util.List;

public record NmsSnmpSnapshot(
    String sysName,
    String sysDescr,
    String sysObjectId,
    List<SnmpPortSnapshot> ports,
    List<SnmpMacEntry> macEntries
) {
}
