package com.smartpatch.panel.service.snmp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector.CollectionException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.snmp4j.PDU;
import org.snmp4j.Snmp;
import org.snmp4j.event.ResponseEvent;
import org.snmp4j.smi.Integer32;
import org.snmp4j.smi.Null;
import org.snmp4j.smi.OID;
import org.snmp4j.smi.OctetString;
import org.snmp4j.smi.UdpAddress;
import org.snmp4j.smi.Variable;
import org.snmp4j.smi.VariableBinding;
import org.snmp4j.transport.DefaultUdpTransportMapping;

class Snmp4jNmsSwitchCollectorTest {

    @Test
    void decodesCapwapStationAndReplacesRoamingSnapshot() throws Exception {
        var oid = new OID("1.3.6.1.2.1.196.1.2.5.1.2.6.170.17.34.51.68.85");
        var rows = Snmp4jNmsSwitchCollector.stations(java.util.List.of(
            new VariableBinding(oid,new OctetString(new byte[]{0,1,2,3,4,5})),
            new VariableBinding(new OID(oid).append(9),new OctetString("invalid"))));
        assertThat(rows).containsExactly(Map.entry("AA1122334455","000102030405"));
        var reader = org.mockito.Mockito.mock(NmsSnmpSwitchCollector.class);
        when(reader.stationTable(any())).thenReturn(rows).thenReturn(Map.of("AA1122334455","000102030406"))
            .thenThrow(new java.io.IOException());
        var provider = new com.smartpatch.panel.topology.CapwapAssociationProvider(reader,"192.0.2.1","fixture");
        provider.poll();
        assertThat(provider.snapshot()).singleElement().matches(a -> a.apIdentity().equals("000102030405"));
        provider.poll();
        assertThat(provider.snapshot()).singleElement().matches(a -> a.apIdentity().equals("000102030406"));
        provider.poll();
        assertThat(provider.snapshot()).isEmpty();
        assertThat(provider.status()).isEqualTo("FAILED");
    }

    private static final String IF_NAME = "1.3.6.1.2.1.31.1.1.1.1";
    private static final String IF_DESCR = "1.3.6.1.2.1.2.2.1.2";
    private static final String BRIDGE_PORT_MAP = "1.3.6.1.2.1.17.1.4.1.2";
    private static final String FDB_ADDRESS = "1.3.6.1.2.1.17.4.3.1.1";
    private static final String FDB_PORT = "1.3.6.1.2.1.17.4.3.1.2";
    private static final String FIRST_MAC_INDEX = ".82.17.34.51.68.85";
    private static final String SECOND_MAC_INDEX = ".18.17.34.51.68.102";

    private final NmsSnmpSwitchCollector collector = new Snmp4jNmsSwitchCollector();
    private final NmsSnmpTarget target = new NmsSnmpTarget(5L, "127.0.0.1", "v2c", "fixture-community");

    @Test
    void collectsAnInterfaceAndItsMacWithAnEmptySysName() {
        var mib = new TreeMap<OID, Variable>();
        mib.put(new OID("1.3.6.1.2.1.2.2.1.2.1"), new OctetString("Ethernet1/0/1"));
        mib.put(new OID("1.0.8802.1.1.2.1.3.7.1.3.17"),new OctetString("Ethernet1/0/1"));
        mib.put(new OID("1.0.8802.1.1.2.1.3.1.0"),new Integer32(4));
        mib.put(new OID("1.0.8802.1.1.2.1.3.2.0"),new OctetString(new byte[]{0,1,2,3,4,6}));
        String remote = "1.0.8802.1.1.2.1.4.1.1.";
        mib.put(new OID(remote+"4.0.17.1"),new Integer32(4));
        mib.put(new OID(remote+"5.0.17.1"),new OctetString(new byte[]{0,1,2,3,4,5}));
        mib.put(new OID(remote+"7.0.17.1"),new OctetString("eth0"));
        mib.put(new OID(remote+"9.0.17.1"),new OctetString("AP-X"));
        mib.put(new OID(remote+"12.0.17.1"),new OctetString(new byte[]{16,0}));
        mib.put(new OID("1.3.6.1.2.1.17.1.4.1.2.9"), new Integer32(1));
        mib.put(new OID("1.3.6.1.2.1.17.4.3.1.1.2.17.34.51.68.85"),
            new OctetString(new byte[] {2, 17, 34, 51, 68, 85}));
        mib.put(new OID("1.3.6.1.2.1.17.4.3.1.2.2.17.34.51.68.85"), new Integer32(9));
        mib.put(new OID("1.3.6.1.2.1.31.1.1.1.1.1"), new OctetString("Ethernet1/0/1"));
        try (var transport = mockConstruction(DefaultUdpTransportMapping.class);
             var session = mockConstruction(Snmp.class, (snmp, context) -> {
                 when(snmp.get(any(), any()))
                     .thenAnswer(call -> reply(snmp, call.getArgument(0), new OctetString()))
                     .thenAnswer(call -> reply(snmp, call.getArgument(0), new OctetString("switch")))
                     .thenAnswer(call -> reply(snmp, call.getArgument(0), new OID("1.3.6.1.4.1.424242")));
                 when(snmp.getNext(any(), any())).thenAnswer(call -> {
                     PDU request = call.getArgument(0);
                     var next = mib.higherEntry(request.get(0).getOid());
                     return next == null ? reply(snmp, request, Null.endOfMibView)
                         : reply(snmp, request, new VariableBinding(next.getKey(), next.getValue()));
                 });
             })) {
            NmsSnmpSnapshot snapshot = collector.collect(target);

            assertThat(snapshot.sysName()).isEmpty();
            assertThat(snapshot.metrics()).containsEntry("localChassis","000102030406");
            assertThat(snapshot.metrics().get("neighbors")).isEqualTo(Map.of(1,java.util.List.of(Map.of(
                "name","AP-X","kind","AP","index","0.17.1","remotePort","eth0",
                "chassis","000102030405","chassisSubtype","4"))));
            assertThat(snapshot.ports()).extracting(SnmpPortSnapshot::ifIndex).containsExactly(1);
            assertThat(snapshot.macEntries()).containsExactly(new SnmpMacEntry(1, "02:11:22:33:44:55", null));
        }
    }

    @Test
    void identifiesWhenTheDeviceDoesNotReplyToTheSysNameRequest() {
        try (var transport = mockConstruction(DefaultUdpTransportMapping.class);
             var session = mockConstruction(Snmp.class, (snmp, context) ->
                 when(snmp.get(any(), any()))
                     .thenAnswer(call -> new ResponseEvent<>(snmp, null, call.<PDU>getArgument(0), null, null, 0L)))) {
            assertThatThrownBy(() -> collector.collect(target)).isInstanceOf(CollectionException.class)
                .hasMessageContaining("sysName 未收到响应").hasMessageContaining("UDP 161");
        }
    }

    @Test
    void identifiesAnUnreadableSysNameInAReply() {
        try (var transport = mockConstruction(DefaultUdpTransportMapping.class);
             var session = mockConstruction(Snmp.class, (snmp, context) ->
                 when(snmp.get(any(), any())).thenAnswer(call -> reply(snmp, call.getArgument(0), Null.noSuchObject)))) {
            assertThatThrownBy(() -> collector.collect(target)).isInstanceOf(CollectionException.class)
                .hasMessageContaining("已响应").hasMessageContaining("sysName 不可读");
        }
    }

    @Test
    void identifiesTheBridgeTableWhenItsWalkTimesOutAfterTheFirstRow() {
        OID firstBridgePort = new OID(BRIDGE_PORT_MAP + ".1");
        try (var transport = mockConstruction(DefaultUdpTransportMapping.class);
             var session = mockConstruction(Snmp.class, (snmp, context) -> {
                 when(snmp.get(any(), any())).thenAnswer(call -> reply(snmp, call.getArgument(0), new OctetString("switch")));
                 when(snmp.getNext(any(), any())).thenAnswer(call -> {
                     PDU request = call.getArgument(0);
                     if (BRIDGE_PORT_MAP.equals(request.get(0).getOid().toDottedString())) {
                         return reply(snmp, request, new VariableBinding(firstBridgePort, new Integer32(1)));
                     }
                     if (firstBridgePort.equals(request.get(0).getOid())) {
                         return new ResponseEvent<>(snmp, null, request, null, null, 0L);
                     }
                     return reply(snmp, request, Null.endOfMibView);
                 });
             })) {
            assertThatThrownBy(() -> collector.collect(target)).isInstanceOf(CollectionException.class)
                .hasMessageContaining("表读取超时").hasMessageContaining(BRIDGE_PORT_MAP).hasMessageContaining("已读取 1 行");
        }
    }

    @Test
    void collectsOutOfOrderMacAddressesAndPorts() {
        var replies = new HashMap<OID, VariableBinding>();
        mapWalk(replies, IF_DESCR,
            row(IF_DESCR + ".1", new OctetString("Ethernet1/0/1")),
            row(IF_DESCR + ".2", new OctetString("Ethernet1/0/2")));
        mapWalk(replies, BRIDGE_PORT_MAP,
            row(BRIDGE_PORT_MAP + ".9", new Integer32(2)),
            row(BRIDGE_PORT_MAP + ".10", new Integer32(1)));
        mapWalk(replies, FDB_ADDRESS,
            row(FDB_ADDRESS + FIRST_MAC_INDEX, new OctetString(new byte[] {82, 17, 34, 51, 68, 85})),
            row(FDB_ADDRESS + SECOND_MAC_INDEX, new OctetString(new byte[] {18, 17, 34, 51, 68, 102})));
        mapWalk(replies, FDB_PORT,
            row(FDB_PORT + FIRST_MAC_INDEX, new Integer32(9)),
            row(FDB_PORT + SECOND_MAC_INDEX, new Integer32(10)));

        assertThat(collectFrom(replies).macEntries()).containsExactly(
            new SnmpMacEntry(2, "52:11:22:33:44:55", null),
            new SnmpMacEntry(1, "12:11:22:33:44:66", null));
    }

    @Test
    void rejectsACycleInAnOutOfOrderMacTable() {
        var replies = new HashMap<OID, VariableBinding>();
        VariableBinding first = row(FDB_PORT + FIRST_MAC_INDEX, new Integer32(9));
        VariableBinding second = row(FDB_PORT + SECOND_MAC_INDEX, new Integer32(10));
        mapWalk(replies, FDB_PORT, first, second, first);

        assertThatThrownBy(() -> collectFrom(replies)).isInstanceOf(CollectionException.class)
            .hasMessageContaining("OID 重复").hasMessageContaining(FDB_PORT).hasMessageContaining("已读取 2 行");
    }

    @Test
    void stillRequiresAnIncreasingInterfaceWalk() {
        var replies = new HashMap<OID, VariableBinding>();
        mapWalk(replies, IF_NAME,
            row(IF_NAME + ".2", new OctetString("Ethernet1/0/2")),
            row(IF_NAME + ".1", new OctetString("Ethernet1/0/1")));

        assertThatThrownBy(() -> collectFrom(replies)).isInstanceOf(CollectionException.class)
            .hasMessageContaining("OID 未递增").hasMessageContaining(IF_NAME);
    }

    @Test void mapsUniqueVlanButDoesNotGuessSharedDomain() {
        var replies = new HashMap<OID,VariableBinding>();
        String fdb="1.3.6.1.2.1.17.7.1.2.2.1.2", vlan="1.3.6.1.2.1.17.7.1.4.2.1.3";
        mapWalk(replies,BRIDGE_PORT_MAP,row(BRIDGE_PORT_MAP+".9",new Integer32(2)));
        mapWalk(replies,fdb,row(fdb+".7"+FIRST_MAC_INDEX,new Integer32(9)));
        mapWalk(replies,vlan,row(vlan+".0.100",new Integer32(7)));
        assertThat(collectFrom(replies).macEntries()).containsExactly(new SnmpMacEntry(2,"52:11:22:33:44:55",100));
        mapWalk(replies,vlan,row(vlan+".0.100",new Integer32(7)),row(vlan+".0.200",new Integer32(7)));
        assertThat(collectFrom(replies).macEntries()).containsExactly(new SnmpMacEntry(2,"52:11:22:33:44:55",null));
    }

    @Test void acceptsNumericVendorHealthWithoutTreatingMissingSensorsAsZero() {
        var replies = new HashMap<OID,VariableBinding>();
        String sensor="1.3.6.1.4.1.999.1.2.3";
        mapWalk(replies,sensor,row(sensor+".1",new Integer32(32)),row(sensor+".2",new OctetString("unknown")));
        var device = new NmsSnmpTarget(5L,"127.0.0.1","v2c","fixture",false,false,
            Map.of("temperature",sensor,"memory",sensor+".4"));
        var metrics = collectFrom(replies,device).metrics();
        assertThat(metrics).containsEntry("temperature",Map.of("1","32")).doesNotContainKey("memory");
    }

    private void mapWalk(Map<OID, VariableBinding> replies, String baseOid, VariableBinding... rows) {
        OID current = new OID(baseOid);
        for (VariableBinding row : rows) {
            replies.put(current, row);
            current = row.getOid();
        }
    }

    private VariableBinding row(String oid, Variable value) {
        return new VariableBinding(new OID(oid), value);
    }

    private NmsSnmpSnapshot collectFrom(Map<OID, VariableBinding> walkReplies) {
        return collectFrom(walkReplies,target);
    }

    private NmsSnmpSnapshot collectFrom(Map<OID, VariableBinding> walkReplies,NmsSnmpTarget target) {
        try (var transport = mockConstruction(DefaultUdpTransportMapping.class);
             var session = mockConstruction(Snmp.class, (snmp, context) -> {
                 when(snmp.get(any(), any())).thenAnswer(call -> reply(snmp, call.getArgument(0), new OctetString("switch")));
                 when(snmp.getNext(any(), any())).thenAnswer(call -> {
                     PDU request = call.getArgument(0);
                     VariableBinding next = walkReplies.get(request.get(0).getOid());
                     return next == null ? reply(snmp, request, Null.endOfMibView) : reply(snmp, request, next);
                 });
             })) {
            return collector.collect(target);
        }
    }

    private ResponseEvent<UdpAddress> reply(Snmp snmp, PDU request, Variable value) {
        return reply(snmp, request, new VariableBinding(request.get(0).getOid(), value));
    }

    private ResponseEvent<UdpAddress> reply(Snmp snmp, PDU request, VariableBinding binding) {
        PDU response = new PDU();
        response.setType(PDU.RESPONSE);
        response.add(binding);
        return new ResponseEvent<>(snmp, null, request, response, null, 0L);
    }

    @Test void vlanIndexedReplayRetainsSuccessfulContextAndExcludesSelf() {
        var replies=new HashMap<OID,VariableBinding>();
        mapWalk(replies,IF_DESCR,row(IF_DESCR+".2",new OctetString("Gi1/0/2")));
        mapWalk(replies,BRIDGE_PORT_MAP,row(BRIDGE_PORT_MAP+".9",new Integer32(2)));
        mapWalk(replies,FDB_PORT,row(FDB_PORT+FIRST_MAC_INDEX,new Integer32(9)),
            row(FDB_PORT+SECOND_MAC_INDEX,new Integer32(9)));
        String status="1.3.6.1.2.1.17.4.3.1.3";
        mapWalk(replies,status,row(status+FIRST_MAC_INDEX,new Integer32(3)),row(status+SECOND_MAC_INDEX,new Integer32(4)));
        var policy=new MibPolicy("lab/blue",Map.of(),java.util.Set.of(100,200));
        var device=new NmsSnmpTarget(5L,"127.0.0.1","v2c","fixture",false,false,Map.of(),policy);
        try (var transport=mockConstruction(DefaultUdpTransportMapping.class);
             var session=mockConstruction(Snmp.class,(snmp,context)->{
                 when(snmp.get(any(),any())).thenAnswer(call->reply(snmp,call.getArgument(0),new OctetString("switch")));
                 when(snmp.getNext(any(),any())).thenAnswer(call->{
                     PDU request=call.getArgument(0);
                     org.snmp4j.CommunityTarget<?> agent=call.getArgument(1);
                     String secret=agent.getCommunity().toString();
                     if (secret.equals("fixture@200")) return new ResponseEvent<>(snmp,null,request,null,null,0L);
                     var next=replies.get(request.get(0).getOid());
                     return next==null?reply(snmp,request,Null.endOfMibView):reply(snmp,request,next);
                 });
             })) {
            var result=collector.collect(device);
            assertThat(result.macEntries()).containsExactly(new SnmpMacEntry(2,"52:11:22:33:44:55",100));
            assertThat(result.metrics()).containsEntry("fdbComplete",false);
            assertThat(result.metrics().toString()).contains("FDB@200","TIMEOUT").doesNotContain("fixture");
        }
    }
}
