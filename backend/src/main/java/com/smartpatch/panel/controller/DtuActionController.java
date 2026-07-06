package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.AlertService;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dtus")
@RequiredArgsConstructor
public class DtuActionController {

    private final JdbcTemplate jdbcTemplate;
    private final AlertService alertService;

    @PostMapping("/{id}/heartbeat")
    public Map<String, Object> heartbeat(
        @PathVariable Long id,
        @RequestParam(defaultValue = "ONLINE") String onlineStatus,
        @RequestParam(defaultValue = "heartbeat ok") String message
    ) {
        jdbcTemplate.update(
            "update dtu_controllers set online_status = ?, alarm_status = ?, heartbeat_time = ?, updated_at = now() where id = ?",
            onlineStatus,
            "ONLINE".equalsIgnoreCase(onlineStatus) ? "NORMAL" : "WARNING",
            LocalDateTime.now(),
            id
        );
        jdbcTemplate.update(
            "insert into dtu_heartbeats(dtu_id, online_status, message, heartbeat_time) values (?, ?, ?, ?)",
            id,
            onlineStatus,
            message,
            LocalDateTime.now()
        );
        if (!"ONLINE".equalsIgnoreCase(onlineStatus)) {
            alertService.createAlert("DTU_ALARM", "warning", "DTU", id, "DTU 告警", message);
        }
        return jdbcTemplate.queryForMap("select * from dtu_controllers where id = ?", id);
    }
}
