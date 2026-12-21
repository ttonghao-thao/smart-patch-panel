package com.smartpatch.panel.service.snmp;

import java.util.List;
import java.util.Map;

public record NmsSnmpSnapshot(
    String sysName, String sysDescr, String sysObjectId,
    List<SnmpPortSnapshot> ports, List<SnmpMacEntry> macEntries, Map<String,Object> metrics,
    List<MibTables.Forwarding> forwarding, List<MibTables.Neighbor> neighbors
) {
    public NmsSnmpSnapshot(String name,String description,String oid,List<SnmpPortSnapshot> ports,
                           List<SnmpMacEntry> macs,Map<String,Object> metrics) {
        this(name,description,oid,ports,macs,metrics,List.of(),List.of());
    }
    public NmsSnmpSnapshot(String name,String description,String oid,List<SnmpPortSnapshot> ports,List<SnmpMacEntry> macs) {
        this(name,description,oid,ports,macs,Map.of());
    }
}
