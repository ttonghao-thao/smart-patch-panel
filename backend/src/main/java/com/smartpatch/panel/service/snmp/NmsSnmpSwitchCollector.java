package com.smartpatch.panel.service.snmp;

public interface NmsSnmpSwitchCollector {

    NmsSnmpSnapshot collect(NmsSnmpTarget target);

    java.util.Map<String,String> stationTable(NmsSnmpTarget ac) throws java.io.IOException;

    MibTables.Neighbors neighbors(NmsSnmpTarget target) throws java.io.IOException;

    PortCheck checkPort(NmsSnmpTarget target, int index);

    record PortCheck(String status, String diagnostic) {}

    /** A diagnostic suitable for the operator and audit log. */
    final class CollectionException extends RuntimeException {
        public CollectionException(String message) {
            super(message);
        }
    }
}
