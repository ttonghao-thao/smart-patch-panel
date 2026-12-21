package com.smartpatch.panel.service.snmp;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.snmp4j.smi.*;
import static org.assertj.core.api.Assertions.*;

class MibTablesTest {
    final Map<String,List<VariableBinding>> rows=new HashMap<>();
    final MibTables mib=new MibTables(root->rows.getOrDefault(root,List.of()));
    void add(String column,String index,Variable v) {
        String root=MibTables.ROOT+column;
        rows.computeIfAbsent(root,k->new ArrayList<>()).add(new VariableBinding(new OID(root+"."+index),v));
    }

    @Test void lldpAliasMacAndDescriptionRequireUniqueAgreement() {
        mib.port(71).put("alias","LAN-A");
        mib.port(71).put("ifMac","00:11:22:33:44:55");
        mib.port(72).put("alias","LAN-A");
        var bindings = new Snmp4jNmsSwitchCollector.LocalPorts(mib,List.of(
            new SnmpPortSnapshot(71,"GE1","first",6,"UP","UP",1000L),
            new SnmpPortSnapshot(72,"GE2","second",6,"UP","UP",1000L)));
        assertThat(bindings.resolve("1","LAN-A","")).isNull();
        assertThat(bindings.resolve("3","00:11:22:33:44:55","first")).isEqualTo(71);
        assertThat(bindings.resolve("5","GE1","second")).isNull();
        assertThat(bindings.resolve("7","71","")).isNull();
    }

    @Test void missingNeighborStateNeverBecomesAnEndpoint() {
        String key="8.1.4.192.0.2.1";
        add("4.35.1.4",key,new OctetString(new byte[]{0,1,2,3,4,5}));
        add("4.35.1.6",key,new Integer32(3));
        var sample=mib.neighbors();
        assertThat(sample.entries()).isEmpty();
        assertThat(sample.coverage().status()).isEqualTo("PARTIAL");
    }

    @Test void unmappedLearnedAddressBlocksNegativeEvidence() {
        add("17.4.3.1.2","0.1.2.3.4.5",new Integer32(0));
        add("17.4.3.1.3","0.1.2.3.4.5",new Integer32(3));
        mib.bridge(null);
        assertThat(mib.forwarding).isEmpty();
        assertThat(mib.coverage.get("FDB").coverageComplete()).isFalse();
    }

    @Test void failedBridgeWalkKeepsIndependentInterfaceEvidence() {
        var tables=new MibTables(root->{throw new NmsSnmpSwitchCollector.CollectionException("表读取超时");});
        tables.retainInterfaces=true;
        tables.bridge(null);
        assertThat(tables.coverage.get("FDB").status()).isEqualTo("TIMEOUT");
        assertThat(tables.coverage.get("FDB").coverageComplete()).isFalse();
    }

    @Test void sharedDatabaseAndPortLists() {
        add("17.1.4.1.2","9",new Integer32(71));
        add("17.7.1.2.2.1.2","7.0.1.2.3.4.5",new Integer32(9));
        add("17.7.1.2.2.1.3","7.0.1.2.3.4.5",new Integer32(3));
        for(int vlan:List.of(100,200)) add("17.7.1.4.2.1.3","0."+vlan,new Integer32(7));
        add("17.7.1.4.2.1.4","0.100",new OctetString(new byte[]{0,-128}));
        mib.bridge(null);
        var f=mib.forwarding.get(0);
        assertThat(f.vlan()).isNull();
        assertThat(f.candidates()).containsExactly(100,200);
        assertThat(f.ifIndex()).isEqualTo(71);
        assertThat(mib.port(71)).containsEntry("egress",List.of(100));
        assertThat(mib.coverage.get("FDB").coverageComplete()).isTrue();
    }

    @Test void configuredContextsAreBoundedAndIndependent() {
        assertThatThrownBy(()->new MibPolicy("lab",Map.of(),Set.of(4095))).isInstanceOf(IllegalArgumentException.class);
        var failed=new MibTables(root->{throw new NmsSnmpSwitchCollector.CollectionException("表读取超时");});
        failed.bridge(5);
        assertThat(failed.coverage.get("FDB@5").status()).isEqualTo("TIMEOUT");
        assertThat(failed.coverage.get("FDB@5").coverageComplete()).isFalse();
        add("17.1.4.1.2","9",new Integer32(71));
        add("17.4.3.1.2","0.1.2.3.4.5",new Integer32(9));
        add("17.4.3.1.3","0.1.2.3.4.5",new Integer32(4));
        mib.bridge(6);
        assertThat(mib.forwarding.get(0).vlan()).isEqualTo(6);
        assertThat(mib.forwarding.get(0).status()).isEqualTo(4);
    }

    @Test void dualStackRejectsInvalidAndPrefersNewIpv4() {
        var bytes=new OctetString(new byte[]{0,1,2,3,4,5});
        for(String suffix:List.of("8.1.4.192.0.2.1","8.2.16.254.128.0.0.0.0.0.0.0.0.0.0.0.0.0.1","8.1.4.192.0.2.9")) {
            add("4.35.1.4",suffix,bytes);
            add("4.35.1.6",suffix,new Integer32(3));
            add("4.35.1.7",suffix,new Integer32(suffix.endsWith(".9")?7:1));
        }
        for(int host:List.of(1,2,9)) {
            add("4.22.1.2","8.192.0.2."+host,bytes);
            add("4.22.1.4","8.192.0.2."+host,new Integer32(3));
        }
        var entries=mib.neighbors().entries();
        assertThat(entries).hasSize(3);
        assertThat(entries).extracting(MibTables.Neighbor::origin).containsExactly("IP-MIB","IP-MIB","ARP");
        assertThat(entries.get(1).ifIndex()).isEqualTo(8);
        assertThat(entries.get(1).ip()).startsWith("fe80:");
        assertThat(MibTables.address(new OID("2.4.1.2.3.4"),0,false)).isNull();
    }

    @Test void aliasMustReferenceIfIndexAndManagementHasCompoundSuffix() {
        add("47.1.1.1.1.7","42",new OctetString("Gi1/1"));
        add("47.1.1.1.1.5","42",new Integer32(10));
        add("47.1.3.2.1.2","42.0",new OID(MibTables.ROOT+"2.2.1.1.18"));
        mib.identity(new HashMap<>(),true);
        assertThat(mib.port(18)).containsEntry("entityName","Gi1/1");
        String root="1.0.8802.1.1.2.1.4.2.1.3";
        rows.put(root,List.of(new VariableBinding(new OID(root+".0.22.1.1.4.192.0.2.10"),new Integer32(2))));
        assertThat(mib.management()).containsEntry("0.22.1",List.of("192.0.2.10"));
    }
}
