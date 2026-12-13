package com.smartpatch.panel.service.snmp;

public record NmsSnmpTarget(
    Long switchId,
    String host,
    String version,
    String community,
    boolean inventory,
    boolean discovery,
    java.util.Map<String,String> healthColumns
) {
    public NmsSnmpTarget(Long id,String host,String version,String community) {
        this(id,host,version,community,true,true,java.util.Map.of());
    }
    public NmsSnmpTarget {
        healthColumns = java.util.Map.copyOf(healthColumns);
    }

    @Override public String toString() { return "SNMP switch " + switchId; }
}
