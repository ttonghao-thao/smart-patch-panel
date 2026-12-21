package com.smartpatch.panel.topology;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.topology.WirelessAssociationProvider.Association;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TopologyQueryService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final List<WirelessAssociationProvider> wireless;
    @Value("${app.nms.snmp.fixed-delay-ms:300000}")
    long period = 300000;

    public record Path(String id, List<String> nodes, String evidence, Map<String,Object> detail) {}
    public record Graph(Collection<Map<String,Object>> nodes, List<Path> paths, String wirelessStatus) {}

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Graph graph() {
        return build(false);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Graph expanded() {
        return build(true);
    }

    private Graph build(boolean expanded) {
        var graph = new Builder();
        jdbc.queryForList(TopologySql.ASSETS,period).forEach(n -> graph.nodes.put(n.get("id").toString(),n));
        var now = Instant.now();
        var associations = wireless.stream().flatMap(provider -> provider.snapshot().stream())
            .filter(a -> !a.observedAt().isAfter(now) && a.expiresAt().isAfter(now))
            .collect(Collectors.groupingBy(Association::apIdentity));
        for (var row : jdbc.queryForList(TopologySql.PORTS,period,period)) {
            graph.addPort(row);
        }
        graph.resolveBridges();
        String state=wireless.isEmpty() ? "DISABLED" : wireless.get(0).status();
        if (expanded) {
            graph.registered();
            state=graph.collectors(associations,state);
        }
        if (!expanded) associations.values().stream().filter(list -> list.size()==1).forEach(list -> graph.wireless(list.get(0)));
        jdbc.queryForList(TopologySql.MANAGEMENT).forEach(graph::management);
        return new Graph(graph.nodes.values(),graph.paths,state);
    }

    private class Builder {
        final Map<String,Map<String,Object>> nodes = new LinkedHashMap<>();
        final List<Path> paths = new ArrayList<>();

        String node(String id,String kind,String name) {
            nodes.putIfAbsent(id,Map.of("id",id,"kind",kind,"name",name));
            return id;
        }

        void management(Map<String,Object> row) {
            String root = row.get("root").toString();
            var chain = new ArrayList<>(List.of(root));
            if (row.get("bus")!=null)
                chain.add(node(root+":"+row.get("bus"),"BUS","管理口 "+row.get("bus")));
            if (row.get("binding_id")!=null) {
                String panel = (String)row.get("panel");
                chain.add(nodes.containsKey(panel) ? panel :
                    node("binding:"+row.get("binding_id"),"PANEL",row.get("panel_id").toString()));
            }
            if (chain.size()>1) paths.add(new Path("rs:"+chain.get(1)+":"+row.get("binding_id"),chain,"RS485",row));
        }

        final Map<String,List<Path>> apNeighbors = new HashMap<>();

        void addPort(Map<String,Object> row) {
            String root = (String)row.get("root");
            if (!nodes.containsKey(root)) return;
            String id = "port:"+row.get("device_port_id");
            String macs = (String)row.remove("macs");
            String neighbors = (String)row.remove("neighbors");
            var chain = new ArrayList<>(List.of(root));
            for (String key : List.of("panel","point")) {
                String asset = (String)row.get(key);
                if (asset!=null && !nodes.containsKey(asset)) return;
                if (asset!=null) chain.add(asset);
            }
            if (chain.size()>1) paths.add(new Path(id,List.copyOf(chain),"PLANNED_LINK",row));
            String role = Objects.toString(row.get("role"),"UNKNOWN");
            boolean transit = Set.of("UPLINK","DOWNSTREAM","CONFLICT").contains(role) || row.get("bridge")!=null;
            if (neighbors!=null) {
                try {
                    for (var n : mapper.readTree(neighbors)) {
                        String kind = n.path("kind").asText();
                        transit |= "BRIDGE".equals(kind);
                        String name = n.path("name").asText();
                        String chassis = n.path("chassis").asText();
                        var detail = new LinkedHashMap<>(row);
                        detail.put("remote_port",n.path("remotePort").asText());
                        detail.put("chassis",chassis);
                        detail.put("chassis_subtype",n.path("chassisSubtype").asText());
                        detail.put("neighbor_name",name);
                        detail.put("management",n.path("management").asText());
                        detail.put("remote_subtype",n.path("remotePortSubtype").asText());
                        detail.put("relation","NETWORK_ADJACENCY");
                        detail.put("evidence_id",n.path("index").asText());
                        String key = id+":lldp:"+n.path("index").asText();
                        String identity = chassis.replaceAll("[:. -]","").toUpperCase(Locale.ROOT);
                        boolean ap = "4".equals(n.path("chassisSubtype").asText()) && "AP".equals(kind) && identity.matches("[0-9A-F]{12}|[0-9A-F]{16}");
                        String peer = node(ap ? "ap:"+identity : key,kind,name.isBlank() ? chassis : name);
                        var branch = new ArrayList<>(chain);
                        branch.add(peer);
                        Path path = new Path(key,branch,"LLDP",detail);
                        paths.add(path);
                        if (ap) apNeighbors.computeIfAbsent(identity,k -> new ArrayList<>()).add(path);
                    }
                } catch (JsonProcessingException invalid) {
                    throw new IllegalStateException("无法读取邻居快照",invalid);
                }
            }
            if (macs==null || transit || !"UP".equals(row.get("oper_status"))) return;
            try {
                var sightings=mapper.readTree(macs);
                if (sightings.size()>1 || role.startsWith("AP_") || neighbors!=null)
                    chain.add(node("group:"+id,"GROUP","待确认接入组"));
                for (var sighting:sightings) {
                    var detail=new LinkedHashMap<>(row);
                    sighting.fields().forEachRemaining(e->detail.put(e.getKey(),e.getValue().asText("")));
                    String type=chain.get(chain.size()-1).startsWith("group:")?"可能间接接入":"候选位置";
                    if ("UNKNOWN".equals(detail.get("relation"))) type="FDB 状态未知";
                    Object point=row.get("point");
                    if (point!=null && nodes.containsKey(point)) {
                        String expected=Objects.toString(nodes.get(point).get("registered_mac"),"").replaceAll("[:. -]","");
                        if (!expected.isBlank() && !expected.equalsIgnoreCase(sighting.path("mac").asText().replace(":",""))) {
                            detail.put("conflict","登记 MAC 与转发观测不同，需复核");
                        }
                    }
                    if (sighting.path("ip_conflict").asBoolean(false))
                        detail.merge("conflict","同域 IP 近期对应多个 MAC，需复核",(a,b)->a+" · "+b);
                    detail.put("attachment",type);
                    terminal(chain,id,sighting.path("mac").asText(),"FDB",detail);
                }
            } catch (JsonProcessingException invalid) {
                throw new IllegalStateException("无法读取 FDB 证据",invalid);
            }
        }

        // Only merge two managed switches when both fresh LLDP rows identify each other.
        private record Adjacency(Object customer, String local, String port, String peer, String remote) {
            Adjacency reverse() { return new Adjacency(customer,peer,remote,local,port); }
        }

        void resolveBridges() {
            var candidates = new HashMap<Adjacency,List<Integer>>();
            for (int i=0;i<paths.size();i++) {
                Path path = paths.get(i);
                if (!"LLDP".equals(path.evidence()) || !"BRIDGE".equals(nodes.get(path.nodes().get(path.nodes().size()-1)).get("kind"))) continue;
                var local = nodes.get(path.nodes().get(0));
                var detail = path.detail();
                if (local.get("customer_id")==null || !"4".equals(detail.get("chassis_subtype"))
                    || !"5".equals(detail.get("remote_subtype"))) continue;
                String name = Objects.toString(detail.get("local_chassis"),"");
                String port = Objects.toString(detail.get("if_name"),"");
                String peer = Objects.toString(detail.get("chassis"),"");
                if (!name.matches("[0-9A-F][02468ACE][0-9A-F]{10}") || name.equals("000000000000")) continue;
                String remote = Objects.toString(detail.get("remote_port"),"");
                if (name.isBlank() || port.isBlank() || peer.isBlank() || remote.isBlank() || peer.equals(name)) continue;
                var key = new Adjacency(local.get("customer_id"),name,port,peer,remote);
                candidates.computeIfAbsent(key,k -> new ArrayList<>()).add(i);
            }
            candidates.forEach((key,indices) -> {
                var back = candidates.get(key.reverse());
                if (indices.size()!=1 || back==null || back.size()!=1) return;
                Path path = paths.get(indices.get(0));
                var chain = new ArrayList<>(path.nodes());
                nodes.remove(chain.remove(chain.size()-1));
                chain.add(paths.get(back.get(0)).nodes().get(0));
                path.detail().put("reciprocal",true);
                paths.set(indices.get(0),new Path(path.id(),chain,path.evidence(),path.detail()));
            });
        }

        final Map<String,List<String>> registeredPaths=new HashMap<>();
        final Map<String,Set<String>> identities=new HashMap<>();

        void registered() {
            var plans=new HashMap<String,Path>();
            for (var p:paths) if ("PLANNED_LINK".equals(p.evidence()))
                plans.put(p.nodes().get(p.nodes().size()-1),p);
            for (var row:jdbc.queryForList("""
                select 'access:'||d.id id,d.name,d.code,d.mode,d.type_code,d.ip ip_address,
                    array_to_string(d.macs,',') registered_mac,'point:'||t.point_id point,
                    'access:'||d.parent_id parent,'access:'||d.manager_id manager,d.interface_name,
                    cardinality(t.path) depth from access_tree t join access_inventory d on d.id=t.id
                order by depth,d.id
                """)) {
                String id=(String)row.get("id");
                row.put("kind","ACCESS");
                nodes.put(id,row);
                String point=(String)row.get("point");
                String parent=(String)row.get("parent");
                var chain=new ArrayList<String>();
                var detail=new LinkedHashMap<String,Object>();
                if (plans.containsKey(point)) detail.putAll(plans.get(point).detail());
                if (parent!=null) chain.addAll(registeredPaths.get(parent));
                else if (point!=null && nodes.containsKey(point)) {
                    if (plans.containsKey(point)) chain.addAll(plans.get(point).nodes());
                    else chain.add(point);
                }
                chain.add(id);
                registeredPaths.put(id,chain);
                for (String mac:row.get("registered_mac").toString().split(","))
                    if (!mac.isBlank()) identities.computeIfAbsent(mac,k->new HashSet<>()).add(id);
                detail.put("interface_name",row.get("interface_name"));
                detail.put("status","UNKNOWN");
                paths.add(new Path(id,chain,"MANUAL",detail));
                if (row.get("manager")!=null)
                    paths.add(new Path("manage:"+id,List.of((String)row.get("manager"),id),"AC",Map.of("status","UNKNOWN")));
            }
        }

        String collectors(Map<String,List<Association>> associations,String initial) {
            var states=new HashSet<String>();
            states.add(initial);
            var stations=new HashMap<String,Set<String>>();
            associations.forEach((ap,list)->list.forEach(a->a.stations().forEach(st->
                stations.computeIfAbsent(st.mac(),k->new HashSet<>()).add(ap))));
            for (var row:jdbc.queryForList("""
                select 'access:'||device_id source,protocol,last_success observed_at,
                    case when state='READY' and last_success<now()-make_interval(secs=>period_seconds*2)
                    then 'STALE' else state end status, samples::text data,
                    last_success+make_interval(secs=>period_seconds*2) expires
                from access_sources where enabled and protocol<>'IP'
                """)) {
                String source=(String)row.get("source");
                boolean ac="CAPWAP".equals(row.get("protocol"));
                if (ac) states.add(switch ((String)row.get("status")) {
                    case "TRANSPORT_ERROR","SNMP_ERROR","DUPLICATE_SOURCE","CREDENTIAL_ERROR" -> "FAILED";
                    default -> row.get("status").toString();
                });
                String data=(String)row.remove("data");
                if (!"READY".equals(row.get("status"))) continue;
                try {
                    mapper.readTree(data).fields().forEachRemaining(entry->{
                        String mac=entry.getKey(), peer=entry.getValue().asText();
                        if (ac) {
                            stations.computeIfAbsent(mac,k->new HashSet<>()).add(peer);
                            var list=associations.computeIfAbsent(peer,k->new ArrayList<>());
                            var at=((java.sql.Timestamp)row.get("observed_at")).toInstant();
                            var until=((java.sql.Timestamp)row.get("expires")).toInstant();
                            list.add(new Association(peer,"AP · "+peer,at,until,
                                List.of(new WirelessAssociationProvider.Station(mac,null,null))));
                        } else {
                            var detail=new LinkedHashMap<>(row);
                            detail.put("interface_name",peer);
                            terminal(registeredPaths.get(source),source,mac,"FDB",detail);
                        }
                    });
                } catch (JsonProcessingException e) { throw new IllegalStateException("无法解析接入快照",e); }
            }
            associations.forEach((ap,list)->{
                var unique=new TreeMap<String,Association>();
                for (var snapshot:list) for (var station:snapshot.stations()) {
                    if (stations.get(station.mac()).size()!=1) continue;
                    var sample=new Association(ap,snapshot.name(),snapshot.observedAt(),snapshot.expiresAt(),List.of(station));
                    unique.merge(station.mac(),sample,(a,b)->a.observedAt().isAfter(b.observedAt())?a:b);
                }
                unique.values().forEach(this::wireless);
            });
            stations.forEach((mac,aps)->{
                if (aps.size()>1) terminal(List.of(node("group:conflict","GROUP","无线归属冲突")),
                    "conflict",mac,"CONFLICT",Map.of("status","WARNING","candidates",aps));
            });
            return List.of("READY","FAILED","CREDENTIAL_ERROR","STALE","INCOMPLETE","PENDING","NO_EVIDENCE","DISABLED")
                .stream().filter(states::contains).findFirst().orElse(initial);
        }

        void wireless(Association ap) {
            String key = "ap:"+ap.apIdentity();
            var neighbors = apNeighbors.getOrDefault(ap.apIdentity(),List.of());
            boolean linked = neighbors.size()==1;
            var chain = linked ? neighbors.get(0).nodes() : List.of(key);
            var detail = linked ? new LinkedHashMap<>(neighbors.get(0).detail()) : new LinkedHashMap<String,Object>();
            var aliases=identities.getOrDefault(ap.apIdentity(),Set.of());
            if (neighbors.isEmpty() && aliases.size()==1) {
                var registered=aliases.iterator().next();
                if (Set.of("AP","BRIDGE","TUNNEL").contains(nodes.get(registered).get("mode"))) {
                    chain=registeredPaths.get(registered);
                    detail.put("manual_uplink",true);
                }
            }
            if (chain.get(0).equals(key)) node(key,"AP",ap.name());
            detail.put("association_time",ap.observedAt());
            detail.put("ap_identity",ap.apIdentity());
            for (var station : ap.stations()) {
                var stationDetail = new LinkedHashMap<>(detail);
                stationDetail.put("station_ip",station.ip());
                stationDetail.put("station_type",station.deviceType());
                terminal(chain,key,station.mac(),"WIRELESS",stationDetail);
            }
        }

        void terminal(List<String> chain,String id,String address,String source,Map<String,Object> detail) {
            String mac = address.replaceAll("[:. -]","").toUpperCase(Locale.ROOT);
            if ("FDB".equals(source) && (!mac.matches("[0-9A-F][02468ACE][0-9A-F]{10}") || mac.equals("000000000000"))) return;
            var branch = new ArrayList<>(chain);
            String key = id+":"+source+":"+mac;
            if ("FDB".equals(source) && detail.containsKey("scope"))
                key+=":"+detail.get("scope")+":"+detail.get("vlan")+":"+detail.get("fdb_id");
            var candidates=identities.getOrDefault(mac,Set.of());
            if (candidates.size()==1 && !"CONFLICT".equals(source)) {
                String candidate=candidates.iterator().next();
                var path=registeredPaths.get(candidate);
                // A learned address can corroborate an existing branch, never invent a parent.
                if ("TERMINAL".equals(nodes.get(candidate).get("mode")) && path.size()>chain.size()
                    && path.subList(0,chain.size()).equals(chain)) {
                    detail=new LinkedHashMap<>(detail);
                    detail.put("registered_device",candidate);
                }
            }
            branch.add(node(key,"MAC",mac.replaceAll("..(?!$)","$0:")));
            if ("FDB".equals(source) && detail.containsKey("scope")) {
                String scope=detail.get("scope").toString();
                String vlan=detail.get("vlan").toString();
                String customer=detail.get("customer").toString();
                String identity=!scope.isBlank() && !vlan.isBlank() && !customer.isBlank()
                    ? customer+":"+scope+":"+vlan+":"+mac : key;
                var terminal=new LinkedHashMap<>(nodes.get(key));
                terminal.put("identity",identity);
                nodes.put(key,terminal);
            }
            paths.add(new Path(key,branch,source,detail));
        }
    }
}
