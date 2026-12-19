package com.smartpatch.panel.service;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PanelMonitoring {
    private final JdbcTemplate jdbc;

    public record Bus(long dtuId, String code, String name, String location, String dtuStatus, Integer port,
                      List<Map<String,Object>> panels, String state, long online, long offline, long unknown,
                      Integer expected, boolean hidden) {}

    public record Cascade(Bus summary, String warning) {}

    public Optional<Cascade> cascade(long id) {
        var buses = load(id);
        if (buses.isEmpty() || buses.get(0).hidden()) return Optional.empty();
        return Optional.of(combine(buses));
    }

    static Cascade combine(List<Bus> buses) {
        var first = buses.get(0);
        var panels = buses.stream().flatMap(bus -> bus.panels().stream())
            .sorted(Comparator.comparing(p -> (Integer)p.get("address"),Comparator.nullsLast(Integer::compareTo)))
            .toList();
        var summary = summarize(first.dtuId(),first.code(),first.name(),first.location(),first.dtuStatus(),
            null,panels,first.expected(),first.hidden());
        return new Cascade(summary,checkAddresses(summary));
    }

    static String checkAddresses(Bus bus) {
        Integer expected = bus.expected();
        if (expected==null || !"ONLINE".equals(bus.dtuStatus())) return null;
        if (expected<0 || expected>128) return "配置数量越界 " + expected;
        Set<Integer> missing = new TreeSet<>();
        for (int i=1;i<=expected;i++) missing.add(i);
        List<Integer> extra = new ArrayList<>();
        List<Integer> offline = new ArrayList<>();
        int reports = 0;
        for (var panel : bus.panels()) {
            Integer address = (Integer)panel.get("address");
            String state = (String)panel.get("communication");
            if ("UNKNOWN".equals(state) && !Boolean.TRUE.equals(panel.get("address_observed"))) continue;
            reports++;
            if (address==null || !missing.remove(address)) extra.add(address);
            if ("OFFLINE".equals(state)) offline.add(address);
        }
        if (missing.isEmpty() && extra.isEmpty()) return null;
        return "预期 " + expected + "，核对到 " + reports
            + (missing.isEmpty() ? "" : "，缺报地址 " + missing)
            + (extra.isEmpty() ? "" : "，异常地址 " + extra)
            + (offline.isEmpty() ? "" : "，离线地址 " + offline);
    }

    public List<Bus> load(Long id) {
        var rows = jdbc.queryForList("""
            with buses as (
                select dtu_id,port_no from dtu_management_ports
                union select dtu_id,null from dtu_panels where active and management_port is null
            )
            select d.id as controller, d.code,d.name,d.online_status,b.port_no,d.panel_count,d.monitor_hidden,
                p.address,p.position,p.management_port,
                (p.status_received_at >= now()-interval '5 minutes'
                    and p.status_sample_ms between extract(epoch from now()-interval '5 minutes')*1000
                        and extract(epoch from now()+interval '30 seconds')*1000
                    and (d.last_outage_at is null or (p.status_received_at>d.last_outage_at
                        and p.status_sample_ms>extract(epoch from d.last_outage_at)*1000))
                 or (d.last_register_at >= now()-interval '5 minutes' and p.last_seen_at>=d.last_register_at
                    and p.status_received_at is null)) as address_observed,
                concat_ws(' / ',building.name,f.name,room.name,r.name) as location,
                p.id,p.device_id,p.panel_id,p.confirmed_position,p.topology_updated_at,p.communication,
                p.last_success_at,p.offline_since,p.status_received_at,p.status_sample_ms,
                coalesce(nullif(n.panel_name,''),dev.device_id,p.panel_id) as panel_name,
                a.id as alert_id,a.title as alert_title
            from dtu_controllers d left join buses b on b.dtu_id=d.id
            left join panel_runtime p on p.dtu_id=d.id and p.active and p.management_port is not distinct from b.port_no
            left join devices dev on dev.id=p.device_id
            left join nms_patch_panels n on n.device_id=p.device_id and n.panel_code=p.panel_id and n.dtu_id=d.id
            left join racks r on r.id=coalesce(dev.rack_id,d.rack_id)
            left join rooms room on room.id=r.room_id left join floors f on f.id=room.floor_id
            left join buildings building on building.id=f.building_id
            left join lateral (
                select id,title from alerts where lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
                  and (merge_key='DTU:'||d.id
                    or (merge_key='BUS:'||d.id||':'||coalesce(b.port_no,0) and p.communication<>'ONLINE')
                    or merge_key in ('CHANGE:TOPOLOGY:'||p.id,'CHANGE:COMMUNICATION:'||p.id)
                    or (source_type='PATCH_PANEL_PORT' and source_id in
                        (select id from nms_patch_panel_ports where patch_panel_id=n.id)))
                order by (merge_key='DTU:'||d.id) desc nulls last, last_seen_at desc limit 1
            ) a on true
            where not d.archived and (?::bigint is null or d.id=?)
            order by d.id,b.port_no nulls last,p.address nulls last,p.id
            """, id,id);
        Map<String,List<Map<String,Object>>> groups = new LinkedHashMap<>();
        for (var row : rows) groups.computeIfAbsent(row.get("controller")+":"+row.get("port_no"),
            ignored -> new ArrayList<>()).add(row);
        return groups.values().stream().map(PanelMonitoring::summarize).toList();
    }

    static Bus summarize(List<Map<String,Object>> rows) {
        var first = rows.get(0);
        var panels = rows.stream().filter(row -> row.get("id") != null).toList();
        return summarize(((Number)first.get("controller")).longValue(), (String)first.get("code"),
            (String)first.get("name"), (String)first.get("location"), (String)first.get("online_status"),
            (Integer)first.get("port_no"),panels,(Integer)first.get("panel_count"),Boolean.TRUE.equals(first.get("monitor_hidden")));
    }

    private static Bus summarize(long id,String code,String name,String location,String status,Integer port,
                                 List<Map<String,Object>> panels,Integer expected,boolean hidden) {
        long online = panels.stream().filter(r -> "ONLINE".equals(r.get("communication"))).count();
        long offline = panels.stream().filter(r -> "OFFLINE".equals(r.get("communication"))).count();
        long unknown = panels.size()-online-offline;
        String state = panels.isEmpty() ? "EMPTY" :
            "OFFLINE".equals(status) ? "UNREACHABLE" : unknown > 0 ? "UNKNOWN" :
            online == 0 ? "OFFLINE" : offline == 0 ? "ONLINE" : "PARTIAL";
        return new Bus(id,code,name,location,status,port,panels,state,online,offline,unknown,expected,hidden);
    }
}
