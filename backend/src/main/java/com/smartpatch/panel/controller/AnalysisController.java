package com.smartpatch.panel.controller;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis")
@RequiredArgsConstructor
public class AnalysisController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return Map.of(
            "infoPointTrend", infoPointTrend().get("rows"),
            "portUsage", portUsageTrend().get("rows"),
            "rackUsage", rackUUsageTrend().get("rows"),
            "dtuOffline", dtuOffline().get("rows"),
            "alertTop", alertTop().get("rows"),
            "suggestions", capacitySuggestions().get("rows")
        );
    }

    @GetMapping("/info-point-trend")
    public Map<String, Object> infoPointTrend() {
        return dataset("info-point-trend", jdbcTemplate.queryForList(
            """
                select to_char(date_trunc('day', created_at), 'YYYY-MM-DD') as name, count(*) as value
                from info_points
                group by date_trunc('day', created_at)
                order by name
                """
        ));
    }

    @GetMapping("/port-usage-trend")
    public Map<String, Object> portUsageTrend() {
        return dataset("port-usage-trend", jdbcTemplate.queryForList("select status as name, count(*) as value from ports group by status order by value desc"));
    }

    @GetMapping("/rack-u-usage-trend")
    public Map<String, Object> rackUUsageTrend() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select r.name as name,
                       r.capacity_u as capacity,
                       coalesce(sum(d.u_height), 0) as used,
                       round(case when r.capacity_u = 0 then 0 else coalesce(sum(d.u_height), 0)::numeric * 100 / r.capacity_u end, 2) as value
                from racks r
                left join devices d on d.rack_id = r.id
                group by r.id
                order by value desc
                """
        );
        return dataset("rack-u-usage-trend", rows);
    }

    @GetMapping("/dtu-offline")
    public Map<String, Object> dtuOffline() {
        return dataset("dtu-offline", jdbcTemplate.queryForList("select online_status as name, count(*) as value from dtu_controllers group by online_status order by value desc"));
    }

    @GetMapping("/alert-top")
    public Map<String, Object> alertTop() {
        return dataset("alert-top", jdbcTemplate.queryForList("select alert_type as name, count(*) as value from alerts group by alert_type order by value desc limit 10"));
    }

    @GetMapping("/department-resources")
    public Map<String, Object> departmentResources() {
        return dataset("department-resources", jdbcTemplate.queryForList(
            "select coalesce(department, '未设置') as name, count(*) as value from info_point_profiles group by department order by value desc"
        ));
    }

    @GetMapping("/capacity-suggestions")
    public Map<String, Object> capacitySuggestions() {
        return dataset("capacity-suggestions", jdbcTemplate.queryForList("select * from capacity_suggestions order by id desc"));
    }

    @PostMapping("/rebuild-snapshots")
    public Map<String, Object> rebuildSnapshots() {
        jdbcTemplate.update("delete from analysis_snapshots where bucket_time >= now() - interval '1 day'");
        insertSnapshot("INFO_POINT_TOTAL", "all", count("info_points", "1 = 1"));
        insertSnapshot("PORT_USED", "used", count("ports", "status = 'USED'"));
        insertSnapshot("DTU_OFFLINE", "offline", count("dtu_controllers", "online_status <> 'ONLINE'"));
        rebuildSuggestions();
        return Map.of("rebuilt", true, "snapshots", jdbcTemplate.queryForList("select * from analysis_snapshots order by id desc limit 10"));
    }

    private void rebuildSuggestions() {
        long totalPorts = count("ports", "1 = 1");
        long usedPorts = count("ports", "status = 'USED'");
        BigDecimal portRate = totalPorts == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(usedPorts * 100.0 / totalPorts).setScale(2, RoundingMode.HALF_UP);
        if (portRate.compareTo(BigDecimal.valueOf(70)) >= 0) {
            jdbcTemplate.update(
                "insert into capacity_suggestions(suggestion_type, title, content, severity, status, source_type) values ('PORT_CAPACITY', '端口扩容建议', ?, 'high', 'open', 'PORT')",
                "端口使用率已达到 " + portRate + "%，建议评估新增配线架或交换机端口。"
            );
        }
    }

    private Map<String, Object> dataset(String type, List<Map<String, Object>> rows) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("rows", rows);
        result.put("chart", rows);
        return result;
    }

    private void insertSnapshot(String type, String key, long value) {
        jdbcTemplate.update(
            "insert into analysis_snapshots(metric_type, metric_key, metric_value, bucket_time, payload) values (?, ?, ?, ?, ?)",
            type,
            key,
            value,
            LocalDateTime.now(),
            "{}"
        );
    }

    private long count(String table, String where) {
        Long value = jdbcTemplate.queryForObject("select count(*) from " + table + " where " + where, Long.class);
        return value == null ? 0 : value;
    }
}
