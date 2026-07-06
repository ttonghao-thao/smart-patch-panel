package com.smartpatch.panel.service.snmp;

public interface NmsSnmpSwitchCollector {

    NmsSnmpSnapshot collect(NmsSnmpTarget target);
}
