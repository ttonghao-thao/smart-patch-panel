package com.smartpatch.panel.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/screen")
@RequiredArgsConstructor
public class ScreenController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("assets", Map.of(
            "buildings", count("buildings", "1 = 1"),
            "infoPoints", count("info_points", "1 = 1"),
            "ports", count("ports", "1 = 1"),
            "devices", count("devices", "1 = 1"),
            "racks", count("racks", "1 = 1")
        ));
        result.put("links", Map.of(
            "phase1Links", count("links", "1 = 1"),
            "staticLinks", count("static_links", "1 = 1"),
            "dynamicLinks", count("dynamic_links", "1 = 1"),
            "fiberCores", count("fiber_cores", "1 = 1"),
            "usedFiberCores", count("fiber_cores", "status = 'USED'")
        ));
        result.put("alerts", Map.of(
            "unhandled", count("alerts", "status = 'unhandled'"),
            "critical", count("alerts", "severity = 'critical' and status not in ('ignored', 'resolved')"),
            "total", count("alerts", "1 = 1")
        ));
        result.put("dtu", Map.of(
            "total", count("dtu_controllers", "1 = 1"),
            "online", count("dtu_controllers", "online_status = 'ONLINE'"),
            "offline", count("dtu_controllers", "online_status <> 'ONLINE'")
        ));
        result.put("workOrders", Map.of(
            "open", count("work_orders", "status in ('open', 'assigned', 'processing')"),
            "closed", count("work_orders", "status = 'closed'")
        ));
        result.put("recentAlerts", jdbcTemplate.queryForList("select id, alert_no, severity, title, status, last_seen_at from alerts order by id desc limit 8"));
        result.put("topDepartments", jdbcTemplate.queryForList(
            "select coalesce(department, '未设置') as name, count(*) as value from info_point_profiles group by department order by value desc limit 8"
        ));
        result.put("portUsage", jdbcTemplate.queryForList("select status as name, count(*) as value from ports group by status order by value desc"));
        result.put("capacitySuggestions", jdbcTemplate.queryForList("select id, suggestion_type, title, severity, status from capacity_suggestions order by id desc limit 6"));
        return result;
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
}
