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
                      Integer expected, boolean hidden, List<Integer> removedAddresses, Controller controller) {}

    public record Controller(String customerId, Long deviceId, String rack, Integer startU,
                             java.sql.Timestamp lastOnlineAt, boolean canDelete, String rs485Status) {}

    public List<Cascade> cascades() {
        return load(null).stream().filter(bus -> !bus.hidden())
            .map(bus -> new Cascade(bus, checkPositions(bus))).toList();
    }

    public record Cascade(Bus summary, String warning) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public boolean orderConfirmed() {
            return summary.expected()!=null && !physicalOrder(summary).isEmpty()
                && summary.panels().stream().noneMatch(p -> Boolean.TRUE.equals(p.get("register_missing"))
                    || Boolean.TRUE.equals(p.get("register_excess")) || p.get("device_id")==null);
        }

        @com.fasterxml.jackson.annotation.JsonProperty
        public Object cascadeBoundary() {
            var finding = CascadeMonitor.analyze(summary);
            return finding == null ? null : finding.boundary();
        }
    }

    public Optional<Cascade> cascade(long id) {
        var buses = load(id);
        if (buses.isEmpty() || buses.get(0).hidden()) return Optional.empty();
        return Optional.of(combine(buses));
    }

    static Cascade combine(List<Bus> buses) {
        var first = buses.get(0);
        var panels = buses.stream().flatMap(bus -> bus.panels().stream())
            .sorted(Comparator.comparing(p -> (Integer)p.get("position"),Comparator.nullsLast(Integer::compareTo)))
            .toList();
        var summary = summarize(first.dtuId(),first.code(),first.name(),first.location(),first.dtuStatus(),
            first.port(),panels,first.expected(),first.hidden(),first.removedAddresses(),first.controller());
        return new Cascade(summary,checkPositions(summary));
    }

    // Only complete, unambiguous physical positions establish a chain boundary.
    static List<Map<String,Object>> physicalOrder(Bus bus) {
        if (bus.expected()!=null && bus.expected()!=bus.panels().size()) return List.of();
        var ordered = bus.panels().stream().sorted(Comparator.comparing(
            p -> (Integer)p.get("position"), Comparator.nullsLast(Integer::compareTo))).toList();
        for (int i=0; i<ordered.size(); i++) {
            if (!Objects.equals(ordered.get(i).get("position"),i+1)) return List.of();
        }
        return ordered;
    }

    static boolean numberingOnly(Bus bus) {
        return Objects.equals(bus.expected(), bus.panels().size())
            && bus.panels().stream().allMatch(p -> p.get("position") != null
                && !Boolean.TRUE.equals(p.get("register_missing"))
                && !Boolean.TRUE.equals(p.get("register_excess")))
            && physicalOrder(bus).isEmpty();
    }

    static String checkPositions(Bus bus) {
        Integer expected = bus.expected();
        if (expected==null || !"ONLINE".equals(bus.dtuStatus())) return null;
        if (expected<0 || expected>com.smartpatch.panel.mqtt.MqttProtocolValidator.MAX_PANEL_ADDRESS) return "配置数量越界 " + expected;
        Set<Integer> missing = new TreeSet<>();
        for (int i=1;i<=expected;i++) missing.add(i);
        var first = bus.panels().isEmpty() ? Map.of() : bus.panels().get(0);
        if (bus.panels().isEmpty() && bus.removedAddresses().size()==expected) return null;
        for (String value : Objects.toString(first.get("removed_positions"),"").split(",")) {
            if (!value.isEmpty()) missing.remove(Integer.valueOf(value));
        }
        List<Integer> gaps = new ArrayList<>();
        Set<Integer> duplicate = new TreeSet<>();
        Set<Integer> outside = new TreeSet<>();
        int reports = 0;
        int unmapped = 0;
        for (var panel : bus.panels()) {
            Integer position = (Integer)panel.get("position");
            if (Boolean.TRUE.equals(panel.get("register_missing"))) {
                gaps.add(position);
                missing.remove(position);
                continue;
            }
            if ("UNKNOWN".equals(panel.get("communication"))
                && !Boolean.TRUE.equals(panel.get("address_observed"))
                && !Boolean.TRUE.equals(panel.get("address_registered"))
                && !Boolean.TRUE.equals(panel.get("awaiting_status"))) continue;
            reports++;
            if (position==null) unmapped++;
            else if (position<1 || position>expected) outside.add(position);
            else if (!missing.remove(position)) duplicate.add(position);
        }
        boolean interrupted = false;
        boolean upstreamOffline = false;
        for (var panel : physicalOrder(bus)) {
            if ("OFFLINE".equals(panel.get("communication"))) upstreamOffline = true;
            if (upstreamOffline && "ONLINE".equals(panel.get("communication"))) interrupted = true;
        }
        boolean registerMismatch = !gaps.isEmpty() || Boolean.TRUE.equals(first.get("register_excess"));
        if (missing.isEmpty() && duplicate.isEmpty() && outside.isEmpty() && unmapped==0
            && !registerMismatch && !interrupted) return null;
        String counts = !registerMismatch ? "预期 " + expected + "，核对到 " + reports
            : "注册配线架数量为" + first.get("register_expected") + "，实际上报配线架为" + first.get("register_reported");
        return (numberingOnly(bus) ? "位置数据异常，请核对从 1 开始的连续编号，不影响操作。" : "") + counts
            + (gaps.isEmpty() ? "" : "，级联位置 " + gaps + " 注册缺报，按离线展示")
            + (missing.isEmpty() ? "" : "，未核实位置 " + missing)
            + (duplicate.isEmpty() ? "" : "，重复位置 " + duplicate)
            + (outside.isEmpty() ? "" : "，位置越界 " + outside)
            + (unmapped==0 ? "" : "，" + unmapped + " 台未上报位置")
            + (interrupted ? "；请运维人员检查配线架级联关联，正常级联中断后，后续配线架应同时离线" : "");
    }

    public List<Bus> load(Long id) {
        var rows = jdbc.queryForList("""
            with monitored as (
                select * from dtu_monitor_panels where (?::bigint is null or dtu_id=?)
            )
            select d.id as controller, d.code,d.name,d.online_status,1 as port_no,d.panel_count,d.monitor_hidden,
                d.customer_id,d.device_id as controller_device,dr.name as controller_rack,
                dt.start_u as controller_u,d.last_online_at as controller_last_online,
                (d.online_status='OFFLINE' and dt.source_type='MQTT' and dt.device_type='DTU') as controller_can_delete,
                case when d.online_status='ONLINE'
                    and d.panel_summary_ms between extract(epoch from now()-interval '180 seconds')*1000
                                               and extract(epoch from now()+interval '30 seconds')*1000
                    and (d.last_outage_at is null or d.panel_summary_ms>extract(epoch from d.last_outage_at::timestamptz)*1000)
                    then d.rs485_status end as fresh_rs485_status,
                array_to_string(d.removed_panel_addresses,',') as removed_addresses,
                array_to_string(m.removed_positions,',') as removed_positions,
                m.address,m.position,m.management_port,m.register_missing,m.register_online,m.runtime_missing,m.awaiting_status,m.last_online_at,
                (m.communication='OFFLINE' and dev.source_type='MQTT' and m.register_missing is not true) as can_delete,
                m.register_expected,m.register_reported,m.register_excess,
                (m.address=any(d.register_addresses) and d.panel_count=d.register_expected
                    and (d.last_outage_at is null or d.last_register_at>d.last_outage_at)) as address_registered,
                (p.status_received_at >= now()-interval '5 minutes'
                    and p.status_sample_ms between extract(epoch from now()-interval '5 minutes')*1000
                        and extract(epoch from now()+interval '30 seconds')*1000
                    and (d.last_outage_at is null or (p.status_received_at>d.last_outage_at
                        and p.status_sample_ms>extract(epoch from d.last_outage_at::timestamptz)*1000))) as address_observed,
                concat_ws(' / ',building.name,f.name,room.name,r.name) as location,
                p.id,p.device_id,p.panel_id,p.topology_updated_at,m.communication,
                dev.rack_id,dev.start_u,case when dev.rack_id is not null then r.name end as panel_rack,
                p.last_success_at,case when m.register_missing then d.last_register_at else coalesce(m.inferred_since,p.offline_since) end as offline_since,
                p.status_received_at,p.status_sample_ms,
                coalesce(nullif(n.panel_name,''),dev.device_id,p.panel_id) as panel_name,
                a.id as alert_id,a.title as alert_title
            from dtu_controllers d
            left join devices dt on dt.id=d.device_id
            left join racks dr on dr.id=dt.rack_id
            left join monitored m on m.dtu_id=d.id
            left join dtu_panels p on p.id=m.id
            left join devices dev on dev.id=p.device_id
            left join nms_patch_panels n on n.device_id=p.device_id and n.panel_code=p.panel_id and n.dtu_id=d.id
            left join racks r on r.id=coalesce(dev.rack_id,d.rack_id)
            left join rooms room on room.id=r.room_id left join floors f on f.id=room.floor_id
            left join buildings building on building.id=f.building_id
            left join lateral (
                select id,title from alerts where lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
                  and (merge_key='DTU:'||d.id
                    or (merge_key='BUS:'||d.id||':1' and (m.communication<>'ONLINE' or alert_type='RS485_STATUS_ERROR'))
                    or (merge_key='CASCADE:'||d.id and m.register_missing)
                    or merge_key in ('CHANGE:TOPOLOGY:'||p.id,'CHANGE:COMMUNICATION:'||p.id)
                    or (source_type='PATCH_PANEL_PORT' and source_id in
                        (select id from nms_patch_panel_ports where patch_panel_id=n.id)))
                order by (merge_key='DTU:'||d.id) desc nulls last, last_seen_at desc limit 1
            ) a on true
            where not d.archived and (?::bigint is null or d.id=?)
            order by d.id,m.position nulls last,m.address nulls last,p.id
            """, id,id,id,id);
        Map<Long,List<Map<String,Object>>> groups = new LinkedHashMap<>();
        for (var row : rows) groups.computeIfAbsent((Long)row.get("controller"),
            ignored -> new ArrayList<>()).add(row);
        return groups.values().stream().map(PanelMonitoring::summarize).toList();
    }

    static Bus summarize(List<Map<String,Object>> rows) {
        var first = rows.get(0);
        var panels = rows.stream().filter(row -> row.get("id") != null || Boolean.TRUE.equals(row.get("register_missing"))).toList();
        return summarize(((Number)first.get("controller")).longValue(), (String)first.get("code"),
            (String)first.get("name"), (String)first.get("location"), (String)first.get("online_status"),
            (Integer)first.get("port_no"),panels,(Integer)first.get("panel_count"),Boolean.TRUE.equals(first.get("monitor_hidden")),
            Arrays.stream(Objects.toString(first.get("removed_addresses"),"").split(","))
                .filter(value -> !value.isEmpty()).map(Integer::valueOf).toList(),
            new Controller((String)first.get("customer_id"),(Long)first.get("controller_device"),
                (String)first.get("controller_rack"),(Integer)first.get("controller_u"),
                (java.sql.Timestamp)first.get("controller_last_online"),Boolean.TRUE.equals(first.get("controller_can_delete")),
                (String)first.get("fresh_rs485_status")));
    }

    private static Bus summarize(long id,String code,String name,String location,String status,Integer port,
                                 List<Map<String,Object>> panels,Integer expected,boolean hidden,List<Integer> removedAddresses,Controller controller) {
        long online = panels.stream().filter(r -> "ONLINE".equals(r.get("communication"))).count();
        long offline = panels.stream().filter(r -> "OFFLINE".equals(r.get("communication"))).count();
        long unknown = panels.size()-online-offline;
        String state = panels.isEmpty() ? "EMPTY" :
            "OFFLINE".equals(status) ? "UNREACHABLE" : unknown > 0 ? "UNKNOWN" :
            online == 0 ? "OFFLINE" : offline == 0 ? "ONLINE" : "PARTIAL";
        return new Bus(id,code,name,location,status,port,panels,state,online,offline,unknown,expected,hidden,removedAddresses,controller);
    }
}
