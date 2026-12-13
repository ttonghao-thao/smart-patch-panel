package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.snmp4j.PDU;
import org.snmp4j.PDUv1;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.*;

class SwitchTrapReceiverTest {
    @Test void parseAndRedact() {
        PDU pdu=new PDU();
        pdu.setType(PDU.TRAP);
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID,new OID("1.3.6.1.6.3.1.1.5.3")));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.2.2.1.1.19"),new Integer32(19)));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.1.5.0"),new OctetString("sensitive")));
        var event=SwitchTrapReceiver.parse(pdu,Map.of());
        assertThat(event.type()).isEqualTo("LINK_DOWN");
        assertThat(event.index()).isEqualTo(19);
        assertThat(event.bindings().toString()).doesNotContain("sensitive");
    }
    @Test void privateTrapRequiresMapping() {
        var pdu=new PDUv1();
        pdu.setType(PDU.V1TRAP);
        pdu.setGenericTrap(6);
        pdu.setSpecificTrap(10);
        pdu.setEnterprise(new OID("1.3.6.1.4.1.999"));
        assertThat(SwitchTrapReceiver.parse(pdu,Map.of()).type()).isEqualTo("UNKNOWN");
        assertThat(SwitchTrapReceiver.parse(pdu,Map.of("1.3.6.1.4.1.999.0.10","REPORT")).type()).isEqualTo("REPORT");
    }
    @Test void capsBursts() {
        var receiver=new SwitchTrapReceiver(null,null,null);
        receiver.rate=10;
        for(int i=0;i<10000;i++) assertThat(receiver.allow(1)).isEqualTo(i<10);
        assertThat(receiver.allow(2)).isTrue();
    }
}
