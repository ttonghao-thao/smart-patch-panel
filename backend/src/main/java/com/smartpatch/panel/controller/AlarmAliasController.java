package com.smartpatch.panel.controller;

import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alarms")
@RequiredArgsConstructor
public class AlarmAliasController {

    private final AlertCenterController alertCenterController;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String status
    ) {
        return alertCenterController.page(current, size, limit, status, false);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return alertCenterController.detail(id);
    }

    @PostMapping("/{id}/ack")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ack(@PathVariable Long id, Principal principal) {
        return alertCenterController.ack(id, principal);
    }

    @PostMapping("/{id}/ignore")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ignore(@PathVariable Long id, Principal principal) {
        return alertCenterController.ignore(id, principal);
    }

    @PostMapping("/{id}/recover")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> recover(@PathVariable Long id, Principal principal) {
        return alertCenterController.recover(id, principal);
    }

    @GetMapping("/{id}/location")
    public Map<String, Object> location(@PathVariable Long id) {
        return jdbcTemplate.queryForMap(
            """
            select a.id as alarm_id,
                   a.location_summary,
                   ip.floor_id,
                   ip.x_percent,
                   ip.y_percent,
                   ip.code as info_point_code
            from alerts a
            left join info_points ip on a.source_type in ('INFO_POINT', 'INFO_POINT_PORT') and ip.id = a.source_id
            where a.id = ?
            """,
            id
        );
    }

    @GetMapping("/{id}/suggestions")
    public Map<String, Object> suggestions(@PathVariable Long id) {
        Map<String, Object> alarm = jdbcTemplate.queryForMap("select * from alerts where id = ?", id);
        String sourceType = String.valueOf(alarm.getOrDefault("source_type", ""));
        String suggestion = sourceType.contains("PORT")
            ? "建议先执行端口状态刷新、VCT 检测，并核对端口关联关系。"
            : "建议确认告警位置、最近操作记录和设备在线状态。";
        return Map.of("records", java.util.List.of(Map.of("title", "处理建议", "content", suggestion)));
    }
}
