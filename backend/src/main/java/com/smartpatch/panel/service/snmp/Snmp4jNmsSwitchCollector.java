package com.smartpatch.panel.service.snmp;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    private static final String Q_FDB = "1.3.6.1.2.1.17.7.1.2.2.1.2";
    @org.springframework.beans.factory.annotation.Value("${app.nms.snmp.timeout-ms:3000}")
    private int timeout = 3000;
    @org.springframework.beans.factory.annotation.Value("${app.nms.snmp.retries:1}")
    private int retries = 1;
    @org.springframework.beans.factory.annotation.Value("${app.nms.snmp.budget-ms:90000}")
    private long budget = 90000;
    private final ThreadLocal<Long> deadline = new ThreadLocal<>();
    private static final String SYS_DESCR = "1.3.6.1.2.1.1.1.0";
    private static final String SYS_OBJECT_ID = "1.3.6.1.2.1.1.2.0";
    private static final String SYS_NAME = "1.3.6.1.2.1.1.5.0";
    private static final String IF_DESCR = "1.3.6.1.2.1.2.2.1.2";
    private static final String IF_TYPE = "1.3.6.1.2.1.2.2.1.3";
    private static final String IF_SPEED = "1.3.6.1.2.1.2.2.1.5";
    private static final String IF_ADMIN_STATUS = "1.3.6.1.2.1.2.2.1.7";
    private static final String IF_OPER_STATUS = "1.3.6.1.2.1.2.2.1.8";
    private static final String IF_NAME = "1.3.6.1.2.1.31.1.1.1.1";
    private static final String DOT1D_TP_FDB_PORT = "1.3.6.1.2.1.17.4.3.1.2";

    @Override
    public PortCheck checkPort(NmsSnmpTarget target, int index) {
        if (index <= 0) return new PortCheck("UNKNOWN", "Trap 没有可用于 SNMP 复查的 ifIndex");
        try (TransportMapping<UdpAddress> transport = new DefaultUdpTransportMapping();
             Snmp snmp = new Snmp(transport)) {
            transport.listen();
            var communityTarget = target(target);
            String value;
            try {
                value = get(snmp, communityTarget, IF_OPER_STATUS + "." + index, "ifOperStatus");
            } catch (CollectionException error) {
                return new PortCheck("UNKNOWN", error.getMessage());
            }
            return switch (value) {
                case "1" -> new PortCheck("UP", null);
                case "2" -> new PortCheck("DOWN", null);
                default -> new PortCheck("UNKNOWN", "交换机返回的 ifOperStatus 未确认端口为 UP 或 DOWN");
            };
        } catch (CollectionException error) {
            return new PortCheck("FAILED", error.getMessage());
        } catch (IOException error) {
            return new PortCheck("FAILED", "SNMP 端口复查 UDP 通信失败，请检查管理网连通性");
        }
    }

    @Override
    public NmsSnmpSnapshot collect(NmsSnmpTarget target) {
        try (TransportMapping<UdpAddress> transport = new DefaultUdpTransportMapping();
             Snmp snmp = new Snmp(transport)) {
            deadline.set(System.nanoTime()+Math.max(5000,budget)*1000000L);
            transport.listen();
            CommunityTarget<UdpAddress> communityTarget = target(target);
            // RFC 3418 permits an empty sysName in a successful response.
            String sysName = get(snmp, communityTarget, SYS_NAME, "sysName");
            String sysDescr = target.inventory() ? get(snmp, communityTarget, SYS_DESCR, null) : null;
            String sysObjectId = target.inventory() ? get(snmp, communityTarget, SYS_OBJECT_ID, null) : null;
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
            var tables = new MibTables(root->walk(snmp,communityTarget,root),budget);
            tables.retainInterfaces=!ports.isEmpty() && adminStatuses.keySet().containsAll(ifDescrs.keySet())
                && operStatuses.keySet().containsAll(ifDescrs.keySet());
            var contexts=target.policy().contexts();
            tables.bridge(null,contexts.isEmpty());
            for (int vlan:contexts) {
                if (tables.forwarding.size()>=32768 || System.nanoTime()>=deadline.get()) {
                    tables.incomplete("FDB@"+vlan,"上下文采集超出总预算");
                    continue;
                }
                var indexed=target(target);
                indexed.setCommunity(new OctetString(target.community()+"@"+vlan));
                var part=new MibTables(root->walk(snmp,indexed,root));
                part.bridge(vlan);
                int remaining=32768-tables.forwarding.size();
                if (part.forwarding.size()>remaining) part.incomplete("FDB@"+vlan,"转发记录超出总预算");
                tables.forwarding.addAll(part.forwarding.subList(0,Math.min(remaining,part.forwarding.size())));
                tables.coverage.putAll(part.coverage);
            }
            var selected=tables.forwarding.stream()
                .filter(f->f.status()==null || f.status()==3)
                .filter(f->!f.mac().equals("00:00:00:00:00:00") && (Integer.parseInt(f.mac().substring(0,2),16)&1)==0)
                .toList();
            var macEntries=selected.stream().map(f->new SnmpMacEntry(f.ifIndex(),f.mac(),f.vlan())).toList();
            var metrics = new LinkedHashMap<String,Object>();
            metrics.put("complete", tables.retainInterfaces);
            tables.coverage.put("IF",new MibTables.Coverage(Boolean.TRUE.equals(metrics.get("complete"))?"SUCCESS_DATA":"PARTIAL",
                Boolean.TRUE.equals(metrics.get("complete")),Set.of(IF_DESCR,IF_OPER_STATUS,IF_ADMIN_STATUS),""));
            metrics.put("coverage",tables.coverage);
            metrics.put("interfaces",tables.interfaces);
            metrics.put("networkScope",target.policy().scope());
            metrics.put("gateway",target.policy().gateway());
            metrics.put("fdbRange",List.of(target.policy().scope(),contexts,selected.stream().map(MibTables.Forwarding::context).distinct().sorted().toList(),
                tables.vlans));
            metrics.put("fdbComplete",contexts.isEmpty()?tables.coverage.get("FDB").coverageComplete():
                contexts.stream().allMatch(v->tables.coverage.get("FDB@"+v).coverageComplete()));
            metrics.put("excludedFdb",tables.forwarding.stream().filter(f->f.status()!=null && f.status()!=3).limit(256).toList());
            List<MibTables.Neighbor> ipRows=List.of();
            if (!target.policy().gateway().isEmpty()) ipRows=tables.neighbors().entries();
            else tables.coverage.put("IP",new MibTables.Coverage("NOT_CONFIGURED",false,Set.of(),"未授权网关"));
            tables.coverage.put("STA",new MibTables.Coverage("NOT_CONFIGURED",false,Set.of(),"由接入设备采集"));
            tables.identity(metrics,target.inventory());
            tables.read("IF_EXT",MibTables.ROOT+"2.2.1.6").forEach((key,value)->{
                String mac=MibTables.mac(value);
                if (mac!=null) tables.port(new OID(key).last()).put("ifMac",mac);
            });
            lldp(tables,ports,metrics);
            var agentPorts=ports.stream().map(SnmpPortSnapshot::ifIndex).collect(java.util.stream.Collectors.toSet());
            if (selected.stream().anyMatch(f->!agentPorts.contains(f.ifIndex()))) {
                metrics.put("fdbComplete",false);
                tables.incomplete("FDB","Bridge Port 引用的接口不在 IF-MIB 快照内");
            }
            if (target.discovery()) {
                metrics.put("addresses",tables.ownAddresses());
                var bridge=tables.read("IDENTITY","1.3.6.1.2.1.17.1.1").get("0");
                String address=MibTables.mac(bridge);
                if(address!=null) metrics.put("bridgeMac",address);
            }
            try {
                PDU uptime = new PDU();
                uptime.setType(PDU.GET);
                uptime.add(new VariableBinding(new OID("1.3.6.1.2.1.1.3.0")));
                PDU response = responsePdu(snmp.get(uptime,communityTarget));
                if (response != null && response.size()>0 && response.get(0).getVariable() instanceof org.snmp4j.smi.TimeTicks ticks)
                    metrics.put("ticks",ticks.getValue());
                if (response==null) {
                    metrics.put("partial",true);
                    metrics.put("partialReason", "SNMP 读取 sysUpTime 未收到响应，接口及 MAC 已采集");
                }
                var columns = new LinkedHashMap<String,String>();
                columns.put("inOctets","2.2.1.10");
                columns.put("outOctets","2.2.1.16");
                columns.put("inErrors","2.2.1.14");
                columns.put("outErrors","2.2.1.20");
                columns.put("inDrops","2.2.1.13");
                columns.put("outDrops","2.2.1.19");
                columns.put("crc","10.7.2.1.3");
                columns.put("duplex","10.7.2.1.19");
                columns.put("cpu","25.3.3.1.2");
                columns.put("hcIn","31.1.1.1.6");
                columns.put("hcOut","31.1.1.1.10");
                columns.put("highSpeed","31.1.1.1.15");
                if (target.discovery()) {
                    var physical=new LinkedHashMap<Integer,String>();
                    tables.interfaces.forEach((idx,attrs)->{
                        if (attrs.get("ifMac") instanceof String mac) physical.put(idx,mac);
                    });
                    metrics.put("ifMac",physical);
                    columns.put("vlan","17.7.1.4.3.1.1");
                }
                for (var column : columns.entrySet()) {
                    var values = walkIndexed(snmp,communityTarget,"1.3.6.1.2.1."+column.getValue());
                    if (!values.isEmpty()) metrics.put(column.getKey(),values);
                }
                for (var column : target.healthColumns().entrySet()) {
                    var readings = indexedValues(snmp,communityTarget,column.getValue());
                    readings.values().removeIf(value -> !value.matches("-?[0-9]{1,10}([.][0-9]+)?"));
                    if (!readings.isEmpty()) metrics.put(column.getKey(),readings);
                }
            } catch (CollectionException optional) {
                metrics.put("partial",true);
                metrics.put("partialReason", "接口及 MAC 已采集，附加指标读取失败：" + optional.getMessage());
            } catch (IOException optional) {
                metrics.put("partial",true);
                metrics.put("partialReason", "接口及 MAC 已采集，读取附加指标时 SNMP UDP 通信失败");
            }
            if (Boolean.FALSE.equals(metrics.get("fdbComplete"))) {
                var reasons=tables.coverage.entrySet().stream()
                    .filter(e->contexts.isEmpty()?e.getKey().equals("FDB"):e.getKey().startsWith("FDB@"))
                    .filter(e->!e.getValue().coverageComplete()).limit(3)
                    .map(e->e.getKey()+" "+e.getValue().reason()).toList();
                if (!reasons.isEmpty()) metrics.put("fdbDiagnostic",String.join("，",reasons));
            }
            return new NmsSnmpSnapshot(sysName, sysDescr, sysObjectId, ports, macEntries,metrics,selected,ipRows);
        } catch (IOException error) {
            throw new CollectionException("SNMP UDP 通信失败，请检查采集端网络和交换机管理 IP");
        } finally { deadline.remove(); }
    }

    @Override
    public MibTables.Neighbors neighbors(NmsSnmpTarget gateway) throws IOException {
        try (var transport=new DefaultUdpTransportMapping(); var snmp=new Snmp(transport)) {
            deadline.set(System.nanoTime()+Math.max(5000,budget)*1000000L);
            transport.listen();
            var agent=target(gateway);
            return new MibTables(root->walk(snmp,agent,root)).neighbors();
        } finally { deadline.remove(); }
    }

    // Index each IF once. Zero is an ambiguous match, never an ifIndex.
    static final class LocalPorts {
        private record Key(String type, String value) {}
        private final Map<Key,Integer> indices = new HashMap<>();

        LocalPorts(MibTables tables, List<SnmpPortSnapshot> ports) {
            for (var port : ports) {
                int index = port.ifIndex();
                var attrs = tables.interfaces.getOrDefault(index, Map.of());
                add("1", attrs.get("alias"), index);
                add("3", attrs.get("ifMac"), index);
                add("5", port.ifName(), index);
                for (String type : List.of("description", "7")) {
                    add(type, port.ifName(), index);
                    add(type, port.ifDescr(), index);
                }
                if (!Boolean.TRUE.equals(attrs.get("ambiguous"))) add("7", attrs.get("entityName"), index);
            }
        }

        private void add(String type, Object value, int index) {
            if (value instanceof String text && !text.isBlank())
                indices.merge(new Key(type, text), index, (a,b) -> a.equals(b) ? a : 0);
        }

        Integer resolve(String type, String identity, String description) {
            var byId = indices.get(new Key(type.isEmpty() ? "7" : type, identity));
            var byDescription = indices.get(new Key("description", description));
            if (byId != null && byDescription != null && !byId.equals(byDescription)) return null;
            Integer result = byId == null ? byDescription : byId;
            return result == null || result <= 0 ? null : result;
        }
    }

    private void lldp(MibTables tables,List<SnmpPortSnapshot> ports,Map<String,Object> metrics) {
        String remote="1.0.8802.1.1.2.1.4.1.1.";
        String local="1.0.8802.1.1.2.1.3.7.1.";
        var names=tables.text("LLDP",remote+"9");
        var ids=tables.read("LLDP",remote+"5");
        if (names.isEmpty() && ids.isEmpty()) return;
        var subtypes=tables.text("LLDP",remote+"4");
        var types=tables.text("LLDP",remote+"6");
        var remotePorts=tables.text("LLDP",remote+"7");
        var descriptions=tables.text("LLDP",remote+"10");
        var supported=tables.text("LLDP",remote+"11");
        var capabilities=tables.read("LLDP",remote+"12");
        var management=tables.management();
        var locals=tables.read("LLDP",local+"3");
        String system="1.0.8802.1.1.2.1.3.";
        var localType=tables.text("LLDP",system+"1").get("0");
        var localId=tables.read("LLDP",system+"2").get("0");
        if ("4".equals(localType) && MibTables.mac(localId)!=null)
            metrics.put("localChassis",MibTables.mac(localId).replace(":",""));
        var descriptionsLocal=tables.text("LLDP",local+"4");
        var localTypes=tables.text("LLDP",local+"2");
        var enabled=new LinkedHashMap<String,Integer>();
        var bridges=new LinkedHashMap<Integer,String>();
        var neighbors=new LinkedHashMap<Integer,List<Map<String,String>>>();
        var unresolved=new ArrayList<Map<String,String>>();
        var indices=new java.util.TreeSet<>(ids.keySet());
        indices.addAll(names.keySet());
        var bindings = new LocalPorts(tables, ports);
        for(String suffix:indices) {
            OID key=new OID(suffix);
            if(key.size()!=3) continue;
            String number=""+key.get(1);
            String name=names.getOrDefault(suffix,"");
            String subtype=subtypes.getOrDefault(suffix,"");
            var value=ids.get(suffix);
            String chassis=value instanceof OctetString bytes && "4".equals(subtype)
                ? java.util.HexFormat.of().withUpperCase().formatHex(bytes.getValue()):java.util.Objects.toString(value,"");
            int bits=capabilities.get(suffix) instanceof OctetString b && b.length()>0?b.get(0)&255:0;
            boolean bridge=(bits&0x20)!=0 && (bits&0x14)==0;
            var row=new LinkedHashMap<>(Map.of("name",name,"chassisSubtype",subtype,"chassis",chassis,
                "remotePort",remotePorts.getOrDefault(suffix,""),"index",suffix,
                "kind",(bits&0x10)!=0?"AP":bridge?"BRIDGE":"NEIGHBOR"));
            if (capabilities.containsKey(suffix)) enabled.put(suffix,bits);
            if(types.containsKey(suffix)) row.put("remotePortSubtype",types.get(suffix));
            if(descriptions.containsKey(suffix)) row.put("description",descriptions.get(suffix));
            if(supported.containsKey(suffix)) row.put("supported",supported.get(suffix));
            if(localTypes.containsKey(number)) row.put("localSubtype",localTypes.get(number));
            if(management.containsKey(suffix)) row.put("management",String.join(", ",management.get(suffix)));
            var valueLocal=locals.get(number);
            String type=localTypes.getOrDefault(number,"");
            String identity="3".equals(type)?MibTables.mac(valueLocal):java.util.Objects.toString(valueLocal,"");
            String description=descriptionsLocal.getOrDefault(number,"");
            Integer index = bindings.resolve(type, identity, description);
            if (index == null) { unresolved.add(row); continue; }
            if(bridge) bridges.put(index,name.isBlank()?"LLDP":name);
            neighbors.computeIfAbsent(index,k->new ArrayList<>()).add(row);
        }
        metrics.put("neighbors",neighbors);
        metrics.put("lldpEnabled",enabled);
        metrics.put("unmappedLldp",unresolved);
        metrics.put("lldp",names);
        metrics.put("bridges",bridges);
    }

    // RFC 5833 capwapBaseStationWtpId, indexed by the variable-length station ID.
    static final String STATION_WTP = "1.3.6.1.2.1.196.1.2.5.1.2";

    public Map<String,String> stationTable(NmsSnmpTarget ac) throws IOException {
        deadline.set(System.nanoTime()+Math.max(5000,budget)*1000000L);
        try (TransportMapping<UdpAddress> transport = new DefaultUdpTransportMapping();
             Snmp snmp = new Snmp(transport)) {
            transport.listen();
            return stations(walk(snmp,target(ac),STATION_WTP));
        } finally {
            deadline.remove();
        }
    }

    static Map<String,String> stations(List<VariableBinding> rows) {
        var result = new LinkedHashMap<String,String>();
        OID base = new OID(STATION_WTP);
        for (var row : rows) {
            OID oid = row.getOid();
            if (!oid.startsWith(base) || oid.size()<=base.size()) continue;
            int length = oid.get(base.size());
            if ((length!=6 && length!=8) || oid.size()!=base.size()+1+length
                || !(row.getVariable() instanceof OctetString ap) || (ap.length()!=6 && ap.length()!=8)) continue;
            byte[] station = new byte[length];
            for (int i=0;i<length;i++) {
                int b = oid.get(base.size()+1+i);
                if (b<0 || b>255) throw new CollectionException("无线终端索引无效");
                station[i] = (byte)b;
            }
            var hex = java.util.HexFormat.of().withUpperCase();
            result.put(hex.formatHex(station),hex.formatHex(ap.getValue()));
        }
        return result;
    }

    private CommunityTarget<UdpAddress> target(NmsSnmpTarget target) {
        if (target.community() == null || target.community().isBlank()) {
            throw new CollectionException("请先配置交换机的 SNMP 团体字");
        }
        if (!("v1".equalsIgnoreCase(target.version()) || "v2c".equalsIgnoreCase(target.version()))) {
            throw new CollectionException("请为交换机配置受支持的 SNMP v1 或 v2c");
        }
        @SuppressWarnings("unchecked")
        UdpAddress address = (UdpAddress) GenericAddress.parse("udp:" + target.host() + "/161");
        if (address == null) {
            throw new CollectionException("SNMP 目标地址无效，请核对交换机管理 IP");
        }
        CommunityTarget<UdpAddress> communityTarget = new CommunityTarget<>();
        communityTarget.setCommunity(new OctetString(target.community()));
        communityTarget.setAddress(address);
        communityTarget.setRetries(Math.min(3,Math.max(0,retries)));
        communityTarget.setTimeout(Math.min(10000,Math.max(250,timeout)));
        communityTarget.setVersion("v1".equalsIgnoreCase(target.version()) ? SnmpConstants.version1 : SnmpConstants.version2c);
        return communityTarget;
    }

    private String get(Snmp snmp, CommunityTarget<UdpAddress> target, String oid, String requiredField) throws IOException {
        OID requested = new OID(oid);
        PDU pdu = new PDU();
        pdu.setType(PDU.GET);
        pdu.add(new VariableBinding(requested));
        PDU reply = responsePdu(snmp.get(pdu, target));
        if (reply == null) {
            if (requiredField != null) {
                throw new CollectionException("SNMP 读取 " + requiredField + " 未收到响应，请检查管理 IP、UDP 161、版本、团体字和来源 ACL");
            }
            return null;
        }
        if (reply.getErrorStatus() != PDU.noError || reply.size() == 0
            || reply.get(0).isException() || !requested.equals(reply.get(0).getOid())) {
            if (requiredField != null) {
                throw new CollectionException("交换机已响应，但 SNMP " + requiredField + " 不可读，请检查设备的 MIB 读取权限");
            }
            return null;
        }
        return reply.get(0).getVariable().toString();
    }

    private PDU responsePdu(ResponseEvent<UdpAddress> event) throws IOException {
        if (event == null) {
            return null;
        }
        if (event.getError() != null) {
            throw new IOException(event.getError());
        }
        return event.getResponse();
    }

    private Map<String,String> indexedValues(Snmp snmp,CommunityTarget<UdpAddress> target,String oid) throws IOException {
        var result = new LinkedHashMap<String,String>();
        for (var row : walk(snmp,target,oid)) result.put(row.getOid().toDottedString().substring(oid.length()+1),row.getVariable().toString());
        return result;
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
        Set<OID> visitedMacOids = null;
        if (Q_FDB.equals(baseOid) || DOT1D_TP_FDB_PORT.equals(baseOid) ||
            baseOid.equals(MibTables.ROOT+"17.7.1.2.2.1.3") || baseOid.equals(MibTables.ROOT+"17.4.3.1.3")) {
            // Some switch agents expose forwarding entries out of order. Track cursors so a cycle fails the collection.
            visitedMacOids = new HashSet<>();
            visitedMacOids.add(base);
        }
        while (true) {
            if (System.nanoTime()>deadline.get() || rows.size()>=32768 || Thread.currentThread().isInterrupted()) throw walkFailure("采集超出限制",baseOid,rows.size());
            PDU pdu = new PDU();
            pdu.setType(PDU.GETNEXT);
            pdu.add(new VariableBinding(current));
            PDU reply = responsePdu(snmp.getNext(pdu, target));
            if (reply == null) {
                throw walkFailure("SNMP 表读取超时", baseOid, rows.size());
            }
            if (reply.getErrorStatus() == PDU.noSuchName && target.getVersion() == SnmpConstants.version1) {
                break;
            }
            if (reply.getErrorStatus() != PDU.noError) {
                throw walkFailure("SNMP 表读取返回错误 " + reply.getErrorStatusText(), baseOid, rows.size());
            }
            if (reply.size() == 0) {
                throw walkFailure("SNMP 表响应缺少变量", baseOid, rows.size());
            }
            VariableBinding binding = reply.get(0);
            OID next = binding.getOid();
            if (binding.isException() && binding.getSyntax()!=org.snmp4j.smi.SMIConstants.EXCEPTION_END_OF_MIB_VIEW)
                throw walkFailure("对象不可用，可能未实现或视图不可见",baseOid,rows.size());
            if (binding.isException() || !next.startsWith(base)) {
                break;
            }
            if (visitedMacOids != null) {
                if (!visitedMacOids.add(next)) {
                    throw walkFailure("SNMP MAC 表响应的 OID 重复", baseOid, rows.size());
                }
            } else if (next.compareTo(current) <= 0) {
                throw walkFailure("SNMP 表响应的 OID 未递增", baseOid, rows.size());
            }
            rows.add(binding);
            current = next;
        }
        return rows;
    }

    private CollectionException walkFailure(String reason, String baseOid, int rowsRead) {
        return new CollectionException(reason + "（表 OID " + baseOid + "，已读取 " + rowsRead + " 行）");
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
