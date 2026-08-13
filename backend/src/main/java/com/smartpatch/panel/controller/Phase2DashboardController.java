package com.smartpatch.panel.controller;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class Phase2DashboardController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/phase2-summary")
    public Map<String, Object> summary() {
        long dtuTotal = count("dtu_controllers", "1 = 1");
        long dtuOnline = count("dtu_controllers", "online_status = 'ONLINE'");
        BigDecimal onlineRate = dtuTotal == 0
            ? BigDecimal.ZERO
            : BigDecimal.valueOf(dtuOnline * 100.0 / dtuTotal).setScale(2, RoundingMode.HALF_UP);

        return Map.of(
            "unhandledAlerts", count("alerts", "status = 'unhandled'"),
            "dtuOnlineRate", onlineRate,
            "abnormalPorts", count("ports", "status not in ('FREE', 'USED')"),
            "patchExceptions", count("planned_link_verifications", "state in ('ERROR', 'UNKNOWN')"),
            "pendingCommands", count("commands", "status in ('pending', 'running')"),
            "importFailures", count("import_failures", "1 = 1")
        );
    }

    private long count(String table, String where) {
        Long value = jdbcTemplate.queryForObject("select count(*) from " + table + " where " + where, Long.class);
        return value == null ? 0 : value;
    }
}
