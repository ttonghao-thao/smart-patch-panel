package com.smartpatch.panel.service;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.snmp4j.PDU;
import org.snmp4j.PDUv1;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.*;

/** SNMP4J has decoded BER. Keep the ordered SMI values independent of notification classification. */
final class TrapDecoder {
    private static final String IF_ENTRY = "1.3.6.1.2.1.2.2.1.";
    private static final String ENTERPRISE = "1.3.6.1.4.1.";
    private static final Map<String,String> SCALARS = Map.of(
        "1.3.6.1.2.1.1.1.0", "sysDescr", "1.3.6.1.2.1.1.2.0", "sysObjectID",
        "1.3.6.1.2.1.1.3.0", "sysUpTime", "1.3.6.1.2.1.1.5.0", "sysName",
        "1.3.6.1.6.3.1.1.4.1.0", "snmpTrapOID", "1.3.6.1.6.3.1.1.4.3.0", "snmpTrapEnterprise",
        "1.3.6.1.2.1.17.2.5.0", "dot1dStpDesignatedRoot", "1.3.6.1.2.1.17.2.7.0", "dot1dStpRootPort");
    private static final Map<String,String> COLUMNS = Map.of(
        IF_ENTRY+"1", "ifIndex", IF_ENTRY+"2", "ifDescr", IF_ENTRY+"6", "ifPhysAddress",
        IF_ENTRY+"7", "ifAdminStatus", IF_ENTRY+"8", "ifOperStatus", IF_ENTRY+"9", "ifLastChange",
        "1.3.6.1.2.1.31.1.1.1.1", "ifName", "1.3.6.1.2.1.31.1.1.1.18", "ifAlias");

    record Binding(String oid, String syntax, int tag, String value, String hex, String name, String meaning) {}
    record Notice(String oid, String type, Integer index, Map<String,String> summary,
                  Map<String,Object> header, List<Binding> bindings) {
        boolean known() { return !type.equals("UNKNOWN") && !type.equals("PRIVATE"); }
    }

    static Notice parse(PDU pdu, Map<String,String> vendor) {
        if (pdu == null) return null;
        String oid;
        Map<String,Object> header;
        if (pdu instanceof PDUv1 v1 && pdu.getType() == PDU.V1TRAP) {
            int generic = v1.getGenericTrap();
            if (generic < 0 || generic > 6) return null;
            String enterprise = v1.getEnterprise().toDottedString();
            oid = generic == 6 ? enterprise + ".0." + v1.getSpecificTrap()
                : "1.3.6.1.6.3.1.1.5." + (generic+1);
            header = Map.of("enterprise", enterprise, "agentAddress", v1.getAgentAddress().toString(),
                "genericTrap", generic, "specificTrap", v1.getSpecificTrap(), "timeTicks", v1.getTimestamp());
        } else if (pdu.getType() == PDU.TRAP && pdu.getVariable(SnmpConstants.snmpTrapOID) instanceof OID trap) {
            oid = trap.toDottedString();
            header = Map.of("requestId", pdu.getRequestID().getValue(), "errorStatus", pdu.getErrorStatus(),
                "errorIndex", pdu.getErrorIndex());
        } else return null;
        String type = switch (oid) {
            case "1.3.6.1.6.3.1.1.5.1" -> "COLD_START";
            case "1.3.6.1.6.3.1.1.5.2" -> "WARM_START";
            case "1.3.6.1.6.3.1.1.5.3" -> "LINK_DOWN";
            case "1.3.6.1.6.3.1.1.5.4" -> "LINK_UP";
            case "1.3.6.1.6.3.1.1.5.5" -> "AUTHENTICATION_FAILURE";
            case "1.3.6.1.6.3.1.1.5.6" -> "EGP_NEIGHBOR_LOSS";
            case "1.3.6.1.2.1.17.0.1", "1.3.6.1.2.1.17.0.2" -> "STP";
            default -> vendor.getOrDefault(oid, oid.startsWith(ENTERPRISE) ? "PRIVATE" : "UNKNOWN");
        };
        var indexes = new HashSet<Integer>();
        var summary = new LinkedHashMap<String,String>();
        var bindings = new ArrayList<Binding>();
        for (var b : pdu.getVariableBindings()) {
            String key = b.getOid().toDottedString();
            Variable v = b.getVariable();
            String name = SCALARS.getOrDefault(key, COLUMNS.get(key.substring(0, Math.max(0,key.lastIndexOf('.')))));
            if ("ifIndex".equals(name) && v instanceof Integer32 n && n.getValue() > 0) indexes.add(n.getValue());
            String value = v instanceof TimeTicks ticks ? Long.toString(ticks.getValue())
                : v instanceof OID o ? o.toDottedString() : v.toString();
            String hex = null;
            if (v instanceof OctetString bytes) {
                hex = HexFormat.of().formatHex(bytes.getValue());
                value = new String(bytes.getValue(), StandardCharsets.UTF_8);
                if (value.contains("\uFFFD") || value.contains("\0")) value = null;
            }
            bindings.add(new Binding(key, v.getSyntaxString(), v.getSyntax(), value, hex, name, meaning(name,v)));
            summary.put(key, v instanceof Integer32 || v instanceof UnsignedInteger32 || v instanceof Counter64
                || v instanceof OID ? v.toString() : "[redacted]");
        }
        return new Notice(oid, type, indexes.size() == 1 ? indexes.iterator().next() : null, summary, header, bindings);
    }

    private static String meaning(String name, Variable v) {
        if (v instanceof TimeTicks) return v.toString();
        if (!(v instanceof Integer32 n)) return null;
        boolean oper = "ifOperStatus".equals(name);
        if (!oper && !"ifAdminStatus".equals(name)) return null;
        return switch (n.getValue()) {
            case 1 -> "up";
            case 2 -> "down";
            case 3 -> "testing";
            case 4 -> oper ? "unknown" : null;
            case 5 -> oper ? "dormant" : null;
            case 6 -> oper ? "notPresent" : null;
            case 7 -> oper ? "lowerLayerDown" : null;
            default -> null;
        };
    }
}
