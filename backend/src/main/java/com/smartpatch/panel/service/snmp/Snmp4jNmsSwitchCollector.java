package com.smartpatch.panel.service.snmp;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.snmp4j.CommunityTarget;
import org.snmp4j.PDU;
import org.snmp4j.Snmp;
import org.snmp4j.TransportMapping;
import org.snmp4j.event.ResponseEvent;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.GenericAddress;
import org.snmp4j.smi.OID;
import org.snmp4j.smi.OctetString;
import org.snmp4j.smi.UdpAddress;
import org.snmp4j.smi.VariableBinding;
import org.snmp4j.transport.DefaultUdpTransportMapping;
import org.springframework.stereotype.Service;

@Service
public class Snmp4jNmsSwitchCollector implements NmsSnmpSwitchCollector {

    private static final String SYS_DESCR = "1.3.6.1.2.1.1.1.0";
    private static final String SYS_OBJECT_ID = "1.3.6.1.2.1.1.2.0";
    private static final String SYS_NAME = "1.3.6.1.2.1.1.5.0";
    private static final String IF_DESCR = "1.3.6.1.2.1.2.2.1.2";
    private static final String IF_TYPE = "1.3.6.1.2.1.2.2.1.3";
    private static final String IF_SPEED = "1.3.6.1.2.1.2.2.1.5";
    private static final String IF_ADMIN_STATUS = "1.3.6.1.2.1.2.2.1.7";
    private static final String IF_OPER_STATUS = "1.3.6.1.2.1.2.2.1.8";
    private static final String IF_NAME = "1.3.6.1.2.1.31.1.1.1.1";
    private static final String DOT1D_BASE_PORT_IF_INDEX = "1.3.6.1.2.1.17.1.4.1.2";
    private static final String DOT1D_TP_FDB_ADDRESS = "1.3.6.1.2.1.17.4.3.1.1";
    private static final String DOT1D_TP_FDB_PORT = "1.3.6.1.2.1.17.4.3.1.2";

    @Override
    public NmsSnmpSnapshot collect(NmsSnmpTarget target) {
        try (TransportMapping<UdpAddress> transport = new DefaultUdpTransportMapping();
             Snmp snmp = new Snmp(transport)) {
            transport.listen();
            CommunityTarget<UdpAddress> communityTarget = target(target);
            String sysName = get(snmp, communityTarget, SYS_NAME);
            if (sysName == null || sysName.isBlank()) {
                throw new IllegalStateException("SNMP target did not respond: " + target.host());
            }
            String sysDescr = get(snmp, communityTarget, SYS_DESCR);
            String sysObjectId = get(snmp, communityTarget, SYS_OBJECT_ID);
            Map<Integer, String> ifNames = walkIndexed(snmp, communityTarget, IF_NAME);
            Map<Integer, String> ifDescrs = walkIndexed(snmp, communityTarget, IF_DESCR);
            Map<Integer, String> ifTypes = walkIndexed(snmp, communityTarget, IF_TYPE);
            Map<Integer, String> adminStatuses = walkIndexed(snmp, communityTarget, IF_ADMIN_STATUS);
            Map<Integer, String> operStatuses = walkIndexed(snmp, communityTarget, IF_OPER_STATUS);
            Map<Integer, String> speeds = walkIndexed(snmp, communityTarget, IF_SPEED);
            List<SnmpPortSnapshot> ports = new ArrayList<>();
            for (Integer ifIndex : ifDescrs.keySet()) {
                ports.add(new SnmpPortSnapshot(
                    ifIndex,
                    ifNames.getOrDefault(ifIndex, ifDescrs.get(ifIndex)),
                    ifDescrs.get(ifIndex),
                    integer(ifTypes.get(ifIndex)),
                    status(adminStatuses.get(ifIndex)),
                    status(operStatuses.get(ifIndex)),
                    speedMbps(speeds.get(ifIndex))
                ));
            }
            List<SnmpMacEntry> macEntries = macEntries(snmp, communityTarget);
            return new NmsSnmpSnapshot(sysName, sysDescr, sysObjectId, ports, macEntries);
        } catch (IOException e) {
            throw new IllegalStateException("SNMP collect failed for " + target.host(), e);
        }
    }

    private CommunityTarget<UdpAddress> target(NmsSnmpTarget target) {
        if (target.community() == null || target.community().isBlank()) {
            throw new IllegalStateException("SNMP community is required for " + target.host());
        }
        if (!("v1".equalsIgnoreCase(target.version()) || "v2c".equalsIgnoreCase(target.version()))) {
            throw new IllegalStateException("Unsupported SNMP version for " + target.host());
        }
        @SuppressWarnings("unchecked")
        UdpAddress address = (UdpAddress) GenericAddress.parse("udp:" + target.host() + "/161");
        CommunityTarget<UdpAddress> communityTarget = new CommunityTarget<>();
        communityTarget.setCommunity(new OctetString(target.community()));
        communityTarget.setAddress(address);
        communityTarget.setRetries(1);
        communityTarget.setTimeout(3000);
        communityTarget.setVersion("v1".equalsIgnoreCase(target.version()) ? SnmpConstants.version1 : SnmpConstants.version2c);
        return communityTarget;
    }

    private String get(Snmp snmp, CommunityTarget<UdpAddress> target, String oid) throws IOException {
        PDU pdu = new PDU();
        pdu.setType(PDU.GET);
        pdu.add(new VariableBinding(new OID(oid)));
        ResponseEvent<UdpAddress> response = snmp.get(pdu, target);
        if (response == null || response.getResponse() == null || response.getResponse().size() == 0
            || response.getResponse().getErrorStatus() != PDU.noError || response.getResponse().get(0).isException()) {
            return null;
        }
        return response.getResponse().get(0).getVariable().toString();
    }

    private Map<Integer, String> walkIndexed(Snmp snmp, CommunityTarget<UdpAddress> target, String baseOid) throws IOException {
        Map<Integer, String> rows = new LinkedHashMap<>();
        for (VariableBinding binding : walk(snmp, target, baseOid)) {
            int ifIndex = binding.getOid().last();
            rows.put(ifIndex, binding.getVariable().toString());
        }
        return rows;
    }

    private List<VariableBinding> walk(Snmp snmp, CommunityTarget<UdpAddress> target, String baseOid) throws IOException {
        OID base = new OID(baseOid);
        OID current = base;
        List<VariableBinding> rows = new ArrayList<>();
        while (true) {
            PDU pdu = new PDU();
            pdu.setType(PDU.GETNEXT);
            pdu.add(new VariableBinding(current));
            ResponseEvent<UdpAddress> response = snmp.getNext(pdu, target);
            if (response == null || response.getResponse() == null) {
                throw new IOException("SNMP table request timed out");
            }
            PDU reply = response.getResponse();
            if (reply.getErrorStatus() == PDU.noSuchName && target.getVersion() == SnmpConstants.version1) {
                break;
            }
            if (reply.getErrorStatus() != PDU.noError || reply.size() == 0) {
                throw new IOException("SNMP returned an invalid table response");
            }
            VariableBinding binding = reply.get(0);
            if (binding.isException() || !binding.getOid().startsWith(base)) {
                break;
            }
            if (binding.getOid().compareTo(current) <= 0) {
                throw new IOException("SNMP table cursor did not advance");
            }
            rows.add(binding);
            current = binding.getOid();
        }
        return rows;
    }

    private List<SnmpMacEntry> macEntries(Snmp snmp, CommunityTarget<UdpAddress> target) throws IOException {
        Map<Integer, Integer> bridgeToIfIndex = new HashMap<>();
        for (VariableBinding binding : walk(snmp, target, DOT1D_BASE_PORT_IF_INDEX)) {
            bridgeToIfIndex.put(binding.getOid().last(), binding.getVariable().toInt());
        }
        Map<String, String> oidSuffixToMac = new HashMap<>();
        for (VariableBinding binding : walk(snmp, target, DOT1D_TP_FDB_ADDRESS)) {
            oidSuffixToMac.put(macSuffix(binding.getOid(), DOT1D_TP_FDB_ADDRESS), mac(binding.getVariable().toString()));
        }
        List<SnmpMacEntry> entries = new ArrayList<>();
        for (VariableBinding binding : walk(snmp, target, DOT1D_TP_FDB_PORT)) {
            Integer bridgePort = binding.getVariable().toInt();
            Integer ifIndex = bridgeToIfIndex.get(bridgePort);
            String mac = oidSuffixToMac.get(macSuffix(binding.getOid(), DOT1D_TP_FDB_PORT));
            if (ifIndex != null && mac != null) {
                entries.add(new SnmpMacEntry(ifIndex, mac, null));
            }
        }
        return entries;
    }

    private String macSuffix(OID oid, String baseOid) {
        OID base = new OID(baseOid);
        int[] values = oid.getValue();
        int[] baseValues = base.getValue();
        StringBuilder suffix = new StringBuilder();
        for (int i = baseValues.length; i < values.length; i++) {
            if (suffix.length() > 0) {
                suffix.append('.');
            }
            suffix.append(values[i]);
        }
        return suffix.toString();
    }

    private String mac(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.replace(' ', ':').replace('-', ':').toUpperCase();
        return normalized.contains(":") ? normalized : value.toUpperCase();
    }

    private String status(String value) {
        if ("1".equals(value)) {
            return "UP";
        }
        if ("2".equals(value)) {
            return "DOWN";
        }
        if ("3".equals(value)) {
            return "TESTING";
        }
        return "UNKNOWN";
    }

    private Long speedMbps(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value) / 1_000_000L;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer integer(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException error) {
            return null;
        }
    }
}
