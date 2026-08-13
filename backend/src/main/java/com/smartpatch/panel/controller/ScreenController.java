package com.smartpatch.panel.controller;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/screen")
@RequiredArgsConstructor
public class ScreenController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/overview")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> overview() {
        Map<String, Object> result = new LinkedHashMap<>();
        long usedPorts = count("nms_patch_panel_ports", "actual_jumper_uid is not null and btrim(actual_jumper_uid) <> ''");
        long totalPorts = scalar("select coalesce(sum(greatest(coalesce(port_count, 0), 0)), 0) from nms_patch_panels");
        result.put("assets", Map.of(
            "buildings", count("buildings", "1 = 1"),
            "floors", count("floors", "1 = 1"),
            "rooms", count("rooms", "1 = 1"),
            "racks", count("racks", "1 = 1"),
            "dtus", count("devices", "upper(device_type) = 'DTU'"),
            "patchPanels", count("devices", "upper(device_type) = 'ELECTRONIC_PATCH_PANEL'"),
            "switches", count("devices", "upper(device_type) = 'SWITCH'"),
            "infoPoints", count("info_points", "1 = 1")
        ));
        result.put("dtuUsage", Map.of(
            "online", count("dtu_controllers", "archived = false and upper(online_status) = 'ONLINE'"),
            "total", count("dtu_controllers", "archived = false")
        ));
        result.put("patchPanelPortUsage", Map.of(
            "used", usedPorts,
            "free", Math.max(totalPorts - usedPorts, 0),
            "abnormal", count("nms_patch_panel_ports", "alarm_active = true or upper(compliance_status) in ('MISMATCH', 'ILLEGAL_CONNECT', 'ILLEGAL_DISCONNECT')"),
            "total", totalPorts
        ));
        result.put("infoPointSummary", Map.of(
            "normal", count("info_points", "upper(importance_level) = 'NORMAL'"),
            "important", count("info_points", "upper(importance_level) = 'IMPORTANT'")
        ));
        result.put("activeAlerts", activeAlerts());
        result.put("buildings", buildingOptions());
        result.put("latestEvents", latestEvents());
        result.put("todayChanges", todayChanges());
        result.put("generatedAt", Instant.now().toString());
        return result;
    }

    @GetMapping("/digital-twin")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> digitalTwin(@RequestParam(required = false) Long buildingId) {
        List<Map<String, Object>> buildings = buildingId == null
            ? jdbcTemplate.queryForList("select id, code, name from buildings order by code, id limit 1")
            : jdbcTemplate.queryForList("select id, code, name from buildings where id = ?", buildingId);
        if (buildings.isEmpty()) {
            if (buildingId == null) {
                return Map.of("building", Map.of(), "floors", List.of(), "generatedAt", Instant.now().toString());
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "楼栋不存在");
        }

        Map<String, Object> building = buildings.get(0);
        Long resolvedBuildingId = ((Number) building.get("id")).longValue();
        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            """
            select f.id,
                   f.floor_no,
                   f.name,
                   count(distinct rm.id) as room_count,
                   count(distinct r.id) as rack_count,
                   count(distinct d.id) as device_count,
                   count(distinct dc.id) as dtu_total,
                   count(distinct dc.id) filter (where upper(dc.online_status) = 'ONLINE') as dtu_online,
                   count(distinct a.id) filter (
                       where a.lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
                         and lower(a.status) not in ('ignored', 'resolved', 'closed')
                   ) as alert_count
            from floors f
            left join rooms rm on rm.floor_id = f.id
            left join racks r on r.room_id = rm.id
            left join devices d on d.rack_id = r.id
            left join dtu_controllers dc on dc.rack_id = r.id
            left join alerts a on upper(a.source_type) = 'RACK' and a.source_id = r.id
            where f.building_id = ?
            group by f.id, f.floor_no, f.name
            order by f.floor_no desc, f.id
            """,
            resolvedBuildingId
        );

        List<Map<String, Object>> sceneFloors = floors.stream().map(floor -> {
            Map<String, Object> sceneFloor = new LinkedHashMap<>(floor);
            Long floorId = ((Number) floor.get("id")).longValue();
            sceneFloor.put("rooms", floorRooms(floorId));
            sceneFloor.put("racks", floorRacks(floorId));
            return sceneFloor;
        }).toList();

        return Map.of(
            "building", building,
            "floors", sceneFloors,
            "generatedAt", Instant.now().toString()
        );
    }

    @GetMapping("/config")
    public Map<String, Object> config(@RequestParam(defaultValue = "default") String key) {
        var rows = jdbcTemplate.queryForList("select * from screen_configs where config_key = ? order by id desc limit 1", key);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    @PutMapping("/config")
    public Map<String, Object> saveConfig(@RequestBody Map<String, Object> payload) {
        String key = String.valueOf(payload.getOrDefault("config_key", "default"));
        return jdbcTemplate.queryForMap(
            """
                insert into screen_configs(config_key, title, layout_json, theme)
                values (?, ?, ?, ?)
                on conflict(config_key) do update
                set title = excluded.title,
                    layout_json = excluded.layout_json,
                    theme = excluded.theme,
                    updated_at = now()
                returning *
                """,
            key,
            String.valueOf(payload.getOrDefault("title", "综合布线运营大屏")),
            String.valueOf(payload.getOrDefault("layout_json", "{}")),
            String.valueOf(payload.getOrDefault("theme", "dark"))
        );
    }

    private long count(String table, String where) {
        Long value = jdbcTemplate.queryForObject("select count(*) from " + table + " where " + where, Long.class);
        return value == null ? 0 : value;
    }

    private long scalar(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private List<Map<String, Object>> activeAlerts() {
        return jdbcTemplate.queryForList(
            """
            select id,
                   alert_no,
                   severity,
                   title,
                   lifecycle_status,
                   source_type,
                   last_seen_at
            from alerts
            where lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
              and lower(status) not in ('ignored', 'resolved', 'closed')
            order by case upper(severity)
                         when 'CRITICAL' then 1
                         when 'WARNING' then 2
                         else 3
                     end,
                     last_seen_at desc
            limit 10
            """
        );
    }

    private List<Map<String, Object>> buildingOptions() {
        return jdbcTemplate.queryForList(
            """
            select b.id,
                   b.code,
                   b.name,
                   count(distinct f.id) as floor_count,
                   count(distinct r.id) as rack_count
            from buildings b
            left join floors f on f.building_id = b.id
            left join rooms rm on rm.floor_id = f.id
            left join racks r on r.room_id = rm.id
            group by b.id, b.code, b.name
            order by b.code, b.id
            """
        );
    }

    private List<Map<String, Object>> latestEvents() {
        return jdbcTemplate.queryForList(
            """
            select *
            from (
                select 'PORT-' || id as event_key,
                       'PORT' as category,
                       coalesce(payload -> 'payload' ->> 'event_type', message_type) as event_type,
                       coalesce(
                           dtu_code || ' / ' || (payload -> 'payload' ->> 'panel_id') || ' / Port ' || (payload -> 'payload' ->> 'port_id'),
                           topic
                       ) as title,
                       processed_status as status,
                       received_at as event_time
                from mqtt_messages
                where message_type = 'EVENT' and direction = 'UPLINK'
                union all
                select 'MAC-' || id as event_key,
                       'MAC' as category,
                       event_type,
                       coalesce(nullif(message, ''), mac_address) as title,
                       status,
                       event_time
                from nms_mac_events
                union all
                select 'COMMAND-' || id as event_key,
                       'DEVICE' as category,
                       command_type as event_type,
                       command_no as title,
                       status,
                       coalesce(finished_at, started_at, created_at) as event_time
                from commands
            ) event_stream
            order by event_time desc
            limit 6
            """
        );
    }

    private long todayChanges() {
        return scalar(
            """
            select (select count(*) from mqtt_messages where message_type = 'EVENT' and direction = 'UPLINK' and received_at >= current_date)
                 + (select count(*) from nms_mac_events where event_time >= current_date)
                 + (select count(*) from commands where created_at >= current_date)
            """
        );
    }

    private List<Map<String, Object>> floorRooms(Long floorId) {
        return jdbcTemplate.queryForList(
            """
            select rm.id,
                   rm.code,
                   rm.name,
                   rm.wiring_room,
                   rm.normal_room,
                   count(distinct r.id) as rack_count
            from rooms rm
            left join racks r on r.room_id = rm.id
            where rm.floor_id = ?
            group by rm.id, rm.code, rm.name, rm.wiring_room, rm.normal_room
            order by rm.wiring_room desc, rm.code, rm.id
            """,
            floorId
        );
    }

    private List<Map<String, Object>> floorRacks(Long floorId) {
        return jdbcTemplate.queryForList(
            """
            select r.id,
                   r.code,
                   r.name,
                   r.status,
                   rm.id as room_id,
                   rm.name as room_name,
                   null::numeric as x,
                   null::numeric as y,
                   null::numeric as z,
                   null::numeric as rotation_y,
                   coalesce(r.width_mm / 1000.0, 0.8) as width,
                   coalesce(r.depth_mm / 1000.0, 1.1) as depth,
                   coalesce(r.height_mm / 1000.0, 2.1) as height,
                   count(distinct d.id) as device_count,
                   count(distinct dc.id) as dtu_total,
                   count(distinct dc.id) filter (where upper(dc.online_status) = 'ONLINE') as dtu_online,
                   count(distinct a.id) filter (
                       where a.lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
                         and lower(a.status) not in ('ignored', 'resolved', 'closed')
                   ) as alert_count
            from racks r
            join rooms rm on rm.id = r.room_id
            left join devices d on d.rack_id = r.id
            left join dtu_controllers dc on dc.rack_id = r.id
            left join alerts a on upper(a.source_type) = 'RACK' and a.source_id = r.id
            where rm.floor_id = ?
            group by r.id, r.code, r.name, r.status, r.width_mm, r.depth_mm, r.height_mm,
                     rm.id, rm.name
            order by rm.id, r.display_order, r.id
            """,
            floorId
        );
    }
}
