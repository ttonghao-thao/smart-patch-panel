package com.smartpatch.panel.service.snmp;

import java.io.IOException;
import java.util.*;
import org.snmp4j.smi.*;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector.CollectionException;

/** One agent/context and one poll. Keys are the entire column suffix. */
public final class MibTables {
    interface Reader { List<VariableBinding> walk(String root) throws IOException; }
    public record Coverage(String status, boolean coverageComplete, Set<String> columns, String reason) {}
    public record Forwarding(int ifIndex, int bridgePort, String mac, Long fdbId, Set<Integer> candidates,
                      Integer vlan, Integer status, String context) {}
    private final Reader reader;
    boolean retainInterfaces;
    private final Map<String,Long> spent=new HashMap<>();
    private final long domainBudget;
    private final Set<String> exhausted=new HashSet<>();
    private final Map<String,Set<String>> columns = new TreeMap<>();
    private final Map<String,String> failures = new HashMap<>();
    final Map<String,Coverage> coverage = new TreeMap<>();
    final Map<Integer,Map<String,Object>> interfaces = new TreeMap<>();
    final Map<Long,Set<Integer>> vlans=new TreeMap<>();
    final List<Forwarding> forwarding = new ArrayList<>();
    static final String ROOT = "1.3.6.1.2.1.";
    private static final String BRIDGE = ROOT+"17.";
    private static final String Q = BRIDGE+"7.1.";
    private static final String CURRENT = Q+"4.2.1.";

    MibTables(Reader reader) { this(reader,90000); }

    MibTables(Reader reader,long totalMs) {
        this.reader = reader;
        domainBudget=Math.max(2000,totalMs/6)*1000000L;
    }

    Map<String,Variable> read(String domain,String root) {
        var result = new LinkedHashMap<String,Variable>();
        if (exhausted.contains(domain)) return result;
        if (!domain.startsWith("FDB") && spent.getOrDefault(domain,0L)>=domainBudget) {
            incomplete(domain,"采集域超出时间预算");
            return result;
        }
        long start=System.nanoTime();
        try {
            int prefixSize=new OID(root).size();
            for (var row : reader.walk(root)) {
                if (row.getOid().size()<=prefixSize) {
                    incomplete(domain,"表索引缺失");
                    continue;
                }
                String key = row.getOid().toDottedString().substring(root.length()+1);
                result.put(key,row.getVariable());
            }
            if (!result.isEmpty()) columns.computeIfAbsent(domain,k->new TreeSet<>()).add(root);
        } catch (IOException | CollectionException e) {
            // An invalid cursor or lost base mapping invalidates the legacy default walk.
            if (!retainInterfaces && e instanceof CollectionException failure && domain.equals("FDB")
                && (failure.getMessage().contains("OID 重复") || root.equals(BRIDGE+"1.4.1.2"))) throw failure;
            if (!domain.startsWith("FDB") && !domain.equals("IP")) exhausted.add(domain);
            failures.putIfAbsent(domain,e instanceof IOException ? "UDP 通信失败" : e.getMessage());
        } finally {
            spent.merge(domain,System.nanoTime()-start,Long::sum);
        }
        finish(domain);
        return result;
    }

    void incomplete(String domain,String reason) {
        failures.putIfAbsent(domain,reason);
        finish(domain);
    }

    void finish(String domain) {
        var keys = columns.getOrDefault(domain,Set.of());
        String reason = failures.get(domain);
        String status = reason==null ? keys.isEmpty()?"SUCCESS_EMPTY":"SUCCESS_DATA" :
            !keys.isEmpty()?"PARTIAL":reason.contains("超时")?"TIMEOUT":
            reason.matches("(?i).*(authorization|noAccess|拒绝).*")?"AUTH_ERROR":"NOT_AVAILABLE";
        coverage.put(domain,new Coverage(status,reason==null && !keys.isEmpty(),keys,
            reason!=null?reason:keys.isEmpty()?"无行，无法区分空表、未实现和视图不可见":""));
    }

    static String mac(Variable v) {
        if (!(v instanceof OctetString bytes) || bytes.length()!=6) return null;
        return HexFormat.ofDelimiter(":").withUpperCase().formatHex(bytes.getValue());
    }

    static boolean member(Variable bits,int port) {
        int bit=port-1;
        return port>0 && bits instanceof OctetString bytes && bit/8<bytes.length()
            && (bytes.get(bit/8)&(128>>(bit%8)))!=0;
    }

    Map<String,Object> port(int index) {
        return interfaces.computeIfAbsent(index,k->new TreeMap<>());
    }

    void bridge(Integer context) { bridge(context,true); }

    void bridge(Integer context,boolean defaultFdb) {
        String domain=context==null?"FDB":"FDB@"+context;
        var mapping=read(defaultFdb?domain:"VLAN",BRIDGE+"1.4.1.2");
        var qRows=context==null && defaultFdb?read(domain,Q+"2.2.1.2"):Map.<String,Variable>of();
        boolean q=!qRows.isEmpty();
        var rows=!defaultFdb?Map.<String,Variable>of():q?qRows:read(domain,BRIDGE+"4.3.1.2");
        var statuses=!defaultFdb?Map.<String,Variable>of():read(domain,q?Q+"2.2.1.3":BRIDGE+"4.3.1.3");
        if (mapping.isEmpty() && !rows.isEmpty()) incomplete(domain,"缺少 Bridge Port 映射");
        if (rows.isEmpty() && !failures.containsKey(domain))
            coverage.put(domain,new Coverage("SUCCESS_EMPTY",false,columns.getOrDefault(domain,Set.of()),
                "转发表无行，无法区分空表、未实现和视图不可见"));

        if (!defaultFdb) coverage.put(domain,new Coverage("NOT_CONFIGURED",false,Set.of(),"仅采集指定 VLAN 上下文"));
        if (context==null) {
            read("VLAN",CURRENT+"3").forEach((key,value)->{
                OID suffix=new OID(key);
                if (suffix.size()!=2 || suffix.last()<=0 || suffix.last()>4094) {
                    incomplete("VLAN","VLAN 索引不完整或不在可关联范围");
                    if (q) incomplete(domain,"无法证明 VLAN 与 FDB 完整映射");
                    return;
                }
                vlans.computeIfAbsent(value.toLong(),k->new TreeSet<>()).add(suffix.last());
            });
        }
        if (statuses.keySet().stream().anyMatch(k->!rows.containsKey(k))) incomplete(domain,"FDB 端口与状态索引不一致");
        for (var row:rows.entrySet()) {
            OID suffix=new OID(row.getKey());
            int bridgePort=row.getValue().toInt();
            if (bridgePort==0) {
                var status=statuses.get(row.getKey());
                if (status==null || status.toInt()==3) incomplete(domain,"动态或未知 FDB 缺少端口");
                continue;
            }
            Variable iface=mapping.get(""+bridgePort);
            if (suffix.size()!=(q?7:6) || iface==null || iface.toInt()<=0) {
                incomplete(domain,"转发表端口无法映射");
                continue;
            }
            byte[] bytes=new byte[6];
            boolean valid=true;
            for (int i=0;i<6;i++) {
                int part=suffix.get(i+(q?1:0));
                if (part<0 || part>255) valid=false;
                bytes[i]=(byte)part;
            }
            if (!valid) { incomplete(domain,"MAC 索引无效"); continue; }
            Long id=q?Integer.toUnsignedLong(suffix.get(0)):null;
            Set<Integer> candidates=q?vlans.getOrDefault(id,Set.of()):context==null?Set.of():Set.of(context);
            Variable status=statuses.get(row.getKey());
            if (status==null || status.toInt()<1 || status.toInt()>5) incomplete(domain,"缺少有效 FDB 状态，仅保留候选");
            if (q && candidates.isEmpty()) incomplete(domain,"VLAN 与 FDB 映射缺失");
            forwarding.add(new Forwarding(iface.toInt(),bridgePort,mac(new OctetString(bytes)),id,candidates,
                candidates.size()==1 && !(q && failures.containsKey("VLAN"))?candidates.iterator().next():null,status==null?null:status.toInt(),
                context==null?q?"Q":"BRIDGE":"VLAN@"+context));
        }
        if (context==null) {
            var pvid=read("VLAN",Q+"4.5.1.1");
            mapping.forEach((key,value)->{
                port(value.toInt()).put("bridgePort",key);
                if (pvid.containsKey(key)) port(value.toInt()).put("pvid",pvid.get(key).toInt());
            });
            for (var col:Map.of("egress",CURRENT+"4","untagged",CURRENT+"5",
                    "staticEgress",Q+"4.3.1.2","staticUntagged",Q+"4.3.1.4").entrySet()) {
                var members=read("VLAN",col.getValue());
                if ((long)members.size()*mapping.size()>2000000) {
                    incomplete("VLAN","成员表超出处理预算");
                    continue;
                }
                mapping.forEach((key,value)->{
                    var list=members.entrySet().stream().filter(e->member(e.getValue(),new OID(key).last()))
                        .map(e->new OID(e.getKey()).last()).distinct().sorted().toList();
                    if (!list.isEmpty()) port(value.toInt()).put(col.getKey(),list);
                });
            }
        }
    }
    public record Neighbor(int ifIndex,String ip,String mac,Integer kind,Integer state,Long ticks,String origin) {}
    public record Neighbors(List<Neighbor> entries,Coverage coverage) {}
    static String address(OID index,int offset,boolean legacy) {
        int start=legacy?offset:offset+2;
        if (index.size()<start) return null;
        int size=index.size()-start;
        if (legacy?size!=4:index.get(offset+1)!=size ||
            !(index.get(offset)==1 && size==4 || index.get(offset)==2 && size==16)) return null;
        byte[] bytes=new byte[size];
        for(int i=0;i<size;i++) {
            int value=index.get(start+i);
            if (value<0 || value>255) return null;
            bytes[i]=(byte)value;
        }
        try {
            var ip=java.net.InetAddress.getByAddress(bytes);
            return ip.isMulticastAddress() || ip.isAnyLocalAddress() || ip.isLoopbackAddress()
                || ip.getAddress().length!=size ? null : ip.getHostAddress();
        } catch(java.net.UnknownHostException invalid) { return null; }
    }

    Neighbors neighbors() {
        var entries=new ArrayList<Neighbor>();
        var seen=new HashSet<String>();
        for(boolean legacy:new boolean[]{false,true}) {
            String root=ROOT+(legacy?"4.22.1.":"4.35.1.");
            var addresses=read("IP",root+(legacy?"2":"4"));
            if (addresses.isEmpty()) continue;
            var kinds=read("IP",root+(legacy?"4":"6"));
            var states=legacy?Map.<String,Variable>of():read("IP",root+"7");
            var ticks=legacy?Map.<String,Variable>of():read("IP",root+"5");
            for(var item:addresses.entrySet()) {
                String key=item.getKey();
                OID index=new OID(key);
                String ip=address(index,1,legacy);
                if (ip==null || index.get(0)<=0 || !seen.add(index.get(0)+"/"+ip)) continue;
                String mac=mac(item.getValue());
                if (mac==null || mac.equals("00:00:00:00:00:00") || (Integer.parseInt(mac.substring(0,2),16)&1)!=0) continue;
                Integer kind=kinds.containsKey(key)?kinds.get(key).toInt():null;
                Integer state=states.containsKey(key)?states.get(key).toInt():null;
                if (kind==null || kind<1 || kind>(legacy?4:5) || !legacy && (state==null || state<1 || state>7)) {
                    incomplete("IP","缺少有效邻居类型或状态");
                    continue;
                }
                if (Objects.equals(kind,2) || Objects.equals(state,5) || Objects.equals(state,7)) continue;
                var updated=ticks.get(key);
                entries.add(new Neighbor(index.get(0),ip,mac,kind,state,
                    updated==null?null:updated.toLong(),legacy?"ARP":"IP-MIB"));
            }
        }
        return new Neighbors(List.copyOf(entries),coverage.get("IP"));
    }

    Map<String,String> ownAddresses() {
        var result=new TreeMap<String,String>();
        for(boolean legacy:new boolean[]{false,true})
            read("LOCAL_IP",ROOT+(legacy?"4.20.1.2":"4.34.1.3")).forEach((key,v)->{
                String ip=address(new OID(key),0,legacy);
                if(ip!=null) result.putIfAbsent(ip,v.toString());
            });
        return result;
    }

    void identity(Map<String,Object> metrics,boolean inventory) {
        read("IF_EXT",ROOT+"31.1.1.1.18").forEach((idx,v)->port(new OID(idx).last()).put("alias",v.toString()));
        read("IF_EXT",ROOT+"31.1.2.1.3").forEach((idx,v)->{
            OID key=new OID(idx);
            if(key.size()==2 && key.get(0)>0 && key.get(1)>0 && v.toInt()==1)
                port(key.get(0)).put("lower."+key.get(1),key.get(1));
        });
        String entity=ROOT+"47.1.";
        var names=read("ENTITY",entity+"1.1.1.7");
        var types=read("ENTITY",entity+"1.1.1.5");
        String pointer=ROOT+"2.2.1.1.";
        read("ENTITY",entity+"3.2.1.2").forEach((key,v)->{
            OID alias=new OID(key);
            if (alias.size()!=2 || alias.last()!=0 || !(v instanceof OID oid)
                || !oid.toDottedString().startsWith(pointer) || oid.size()!=new OID(ROOT+"2.2.1.1").size()+1) return;
            String id=""+alias.get(0);
            if(!types.containsKey(id) || types.get(id).toInt()!=10 || !names.containsKey(id)) return;
            var iface=port(oid.last());
            if (iface.put("entity",id)!=null) iface.put("ambiguous",true);
            iface.put("entityName",names.get(id).toString());
        });
        if(!inventory) return;
        var entities=new TreeMap<String,Map<String,String>>();
        for(var col:Map.of(4,"parent",5,"class",7,"name",8,"hardware",9,"firmware",10,"software",
                11,"serial",12,"vendor",13,"model").entrySet()) {
            var data=col.getKey()==7?names:col.getKey()==5?types:read("ENTITY",entity+"1.1.1."+col.getKey());
            data.forEach((key,value)->entities.computeIfAbsent(key,k->new TreeMap<>()).put(col.getValue(),value.toString()));
        }
        metrics.put("entities",entities);
    }

    Map<String,List<String>> management() {
        var result=new TreeMap<String,List<String>>();
        read("LLDP","1.0.8802.1.1.2.1.4.2.1.3").forEach((key,value)->{
            OID index=new OID(key);
            String ip=address(index,3,false);
            if(ip!=null) result.computeIfAbsent(index.get(0)+"."+index.get(1)+"."+index.get(2),k->new ArrayList<>()).add(ip);
        });
        return result;
    }

    Map<String,String> text(String domain,String root) {
        var result=new TreeMap<String,String>();
        read(domain,root).forEach((key,v)->result.put(key,v.toString()));
        return result;
    }
}
