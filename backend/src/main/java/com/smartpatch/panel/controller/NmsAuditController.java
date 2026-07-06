package com.smartpatch.panel.controller;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/nms-audit")
@RequiredArgsConstructor
public class NmsAuditController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/logs")
    public Map<String, Object> logs(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "20") long size,
        @RequestParam(required = false) String keyword
    ) {
        long safeSize = Math.max(1, Math.min(size, 200));
        long offset = Math.max(0, current - 1) * safeSize;
        String like = "%" + (keyword == null ? "" : keyword.toLowerCase()) + "%";
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
            select id, operator_name, action, target_type, target_id, result_status, message, created_at
            from nms_operation_logs
            where lower(coalesce(operator_name, '') || ' ' || coalesce(action, '') || ' ' || coalesce(target_type, '') || ' ' || coalesce(message, '')) like ?
            order by created_at desc
            limit ? offset ?
            """,
            like,
            safeSize,
            offset
        );
        Long total = jdbcTemplate.queryForObject(
            """
            select count(*)
            from nms_operation_logs
            where lower(coalesce(operator_name, '') || ' ' || coalesce(action, '') || ' ' || coalesce(target_type, '') || ' ' || coalesce(message, '')) like ?
            """,
            Long.class,
            like
        );
        return Map.of("records", records, "total", total == null ? 0 : total, "current", current, "size", safeSize);
    }
}
