package com.smartpatch.panel.controller;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/scan-jobs")
@RequiredArgsConstructor
public class ScanController {

    private final JdbcTemplate jdbcTemplate;

    @PostMapping("/mock")
    public Map<String, Object> mock(@RequestBody Map<String, Object> payload) {
        String scanType = String.valueOf(payload.getOrDefault("scan_type", "IP_MAC"));
        String targetRange = String.valueOf(payload.getOrDefault("target_range", "192.168.1.0/24"));
        Map<String, Object> job = jdbcTemplate.queryForMap(
            """
                insert into scan_jobs(scan_type, target_range, status, total_count, success_count, started_at, finished_at)
                values (?, ?, 'success', 3, 3, ?, ?)
                returning *
                """,
            scanType,
            targetRange,
            LocalDateTime.now(),
            LocalDateTime.now()
        );
        Long jobId = ((Number) job.get("id")).longValue();
        List.of(
            List.of("192.168.1.11", "00:11:22:33:44:55", "office-pc-01"),
            List.of("192.168.1.12", "00:11:22:33:44:66", "office-pc-02"),
            List.of("192.168.1.1", "00:11:22:33:44:77", "core-switch")
        ).forEach(item -> jdbcTemplate.update(
            "insert into scan_results(job_id, ip_address, mac_address, hostname, source) values (?, ?, ?, ?, ?)",
            jobId,
            item.get(0),
            item.get(1),
            item.get(2),
            "MOCK"
        ));
        return Map.of("job", job, "results", jdbcTemplate.queryForList("select * from scan_results where job_id = ?", jobId));
    }
}
