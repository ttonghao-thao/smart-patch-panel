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
        associations.values().stream().filter(list -> list.size()==1).forEach(list -> graph.wireless(list.get(0)));
        jdbc.queryForList(TopologySql.MANAGEMENT).forEach(graph::management);
        return new Graph(graph.nodes.values(),graph.paths,wireless.isEmpty() ? "DISABLED" : wireless.get(0).status());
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
                        detail.put("neighbor_name",name);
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
            if (macs.contains(",") || role.startsWith("AP_") || neighbors!=null)
                chain.add(node("group:"+id,"GROUP","待确认接入组"));
            for (String mac : macs.split(",")) terminal(chain,id,mac,"FDB",row);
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
                String name = Objects.toString(local.get("sys_name"),"");
                String port = Objects.toString(detail.get("if_name"),"");
                String peer = Objects.toString(detail.get("neighbor_name"),"");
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

        void wireless(Association ap) {
            String key = node("ap:"+ap.apIdentity(),"AP",ap.name());
            var neighbors = apNeighbors.getOrDefault(ap.apIdentity(),List.of());
            boolean linked = neighbors.size()==1;
            var chain = linked ? neighbors.get(0).nodes() : List.of(key);
            var detail = linked ? new LinkedHashMap<>(neighbors.get(0).detail()) : new LinkedHashMap<String,Object>();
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
            branch.add(node(key,"MAC",mac.replaceAll("..(?!$)","$0:")));
            paths.add(new Path(key,branch,source,detail));
        }
    }
}
