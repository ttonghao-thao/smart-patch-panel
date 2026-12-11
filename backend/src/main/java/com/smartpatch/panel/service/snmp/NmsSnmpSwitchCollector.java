package com.smartpatch.panel.service.snmp;

public interface NmsSnmpSwitchCollector {

    NmsSnmpSnapshot collect(NmsSnmpTarget target);

    /** A diagnostic suitable for the operator and audit log. */
    final class CollectionException extends RuntimeException {
        public CollectionException(String message) {
            super(message);
        }
    }
}
