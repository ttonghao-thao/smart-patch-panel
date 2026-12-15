package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.snmp4j.PDU;
import org.snmp4j.PDUv1;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.*;

class SwitchTrapReceiverTest {
    @Test void containerListenerRequiresPrivateHostAndReportsDestination() throws Exception {
        var receiver = new SwitchTrapReceiver(null, null, null);
        receiver.bind = "container";
        receiver.privateOids = "";
        receiver.port = 0;
        try {
            receiver.hostIp = "0.0.0.0";
            receiver.start();
            assertThat(receiver.status()).containsEntry("state", "ERROR");
            receiver.hostIp = "192.168.10.20";
            receiver.start();
            assertThat(receiver.status()).containsEntry("state", "LISTENING").containsEntry("address", receiver.hostIp);
        } finally {
            receiver.close();
        }
    }

    @Test void parseAndRedact() {
        PDU pdu=new PDU();
        pdu.setType(PDU.TRAP);
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID,new OID("1.3.6.1.6.3.1.1.5.3")));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.2.2.1.1.19"),new Integer32(19)));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.1.5.0"),new OctetString("sensitive")));
        var event=TrapDecoder.parse(pdu,Map.of());
        assertThat(event.type()).isEqualTo("LINK_DOWN");
        assertThat(event.index()).isEqualTo(19);
        assertThat(event.summary().toString()).doesNotContain("sensitive");
    }
    @Test void privateTrapRequiresMapping() {
        var pdu=new PDUv1();
        pdu.setType(PDU.V1TRAP);
        pdu.setGenericTrap(6);
        pdu.setSpecificTrap(10);
        pdu.setEnterprise(new OID("1.3.6.1.4.1.999"));
        assertThat(TrapDecoder.parse(pdu,Map.of()).type()).isEqualTo("PRIVATE");
        assertThat(TrapDecoder.parse(pdu,Map.of("1.3.6.1.4.1.999.0.10","REPORT")).type()).isEqualTo("REPORT");
    }
    @Test void orderedTypedValuesSurviveWithoutMib() {
        var pdu = new PDU();
        pdu.setType(PDU.TRAP);
        var key = new OID("1.3.6.1.4.1.999.1");
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID,key));
        pdu.add(new VariableBinding(key,new OctetString(new byte[]{0,-1})));
        pdu.add(new VariableBinding(key,new Counter64(-1)));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.2.2.1.8.12"),new Integer32(7)));
        for (int i=0;i<70;i++) pdu.add(new VariableBinding(key,new OctetString("中文")));
        var event = TrapDecoder.parse(pdu,Map.of());
        assertThat(event.known()).isFalse();
        assertThat(event.bindings()).hasSize(74);
        assertThat(event.bindings().get(1).hex()).isEqualTo("00ff");
        assertThat(event.bindings().get(2).value()).isEqualTo("18446744073709551615");
        assertThat(event.bindings().get(3).meaning()).isEqualTo("lowerLayerDown");
        assertThat(event.bindings().get(73).value()).isEqualTo("中文");
    }
    @Test void standardV1EventsAndEnterpriseSuffix() {
        var pdu = new PDUv1();
        pdu.setType(PDU.V1TRAP);
        pdu.setEnterprise(new OID("1.3.6.1.4.1.999.0"));
        pdu.setGenericTrap(4);
        assertThat(TrapDecoder.parse(pdu,Map.of()).type()).isEqualTo("AUTHENTICATION_FAILURE");
        pdu.setGenericTrap(6);
        pdu.setSpecificTrap(22);
        assertThat(TrapDecoder.parse(pdu,Map.of()).oid()).isEqualTo("1.3.6.1.4.1.999.0.0.22");
    }

    @Test void capsBursts() {
        var receiver=new SwitchTrapReceiver(null,null,null);
        receiver.rate=10;
        for(int i=0;i<10000;i++) assertThat(receiver.allow(1)).isEqualTo(i<10);
        assertThat(receiver.allow(2)).isTrue();
    }
}
