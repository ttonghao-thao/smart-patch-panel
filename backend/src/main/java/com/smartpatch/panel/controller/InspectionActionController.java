package com.smartpatch.panel.controller;

import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inspection")
@RequiredArgsConstructor
public class InspectionActionController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/qr-lookup")
    public Map<String, Object> qrLookup(@RequestParam String code) {
        var infoPoints = jdbcTemplate.queryForList("select 'INFO_POINT' as type, id, code, name from info_points where code = ? limit 1", code);
        if (!infoPoints.isEmpty()) {
            return infoPoints.get(0);
        }
        var racks = jdbcTemplate.queryForList("select 'RACK' as type, id, code, name from racks where code = ? limit 1", code);
        if (!racks.isEmpty()) {
            return racks.get(0);
        }
        var devices = jdbcTemplate.queryForList(
            "select 'DEVICE' as type, id, device_id as code, device_id as \"deviceId\" from devices where ip_address = ? or device_id = ? limit 1",
            code,
            code
        );
        return devices.isEmpty() ? Map.of("type", "UNKNOWN", "code", code, "name", code) : devices.get(0);
    }

    @PostMapping("/exceptions/{id}/to-work-order")
    public Map<String, Object> exceptionToWorkOrder(@PathVariable Long id, @RequestParam(defaultValue = "admin") String operator) {
        Map<String, Object> exception = jdbcTemplate.queryForMap("select * from inspection_exceptions where id = ?", id);
        Map<String, Object> order = jdbcTemplate.queryForMap(
            """
                insert into work_orders(order_no, title, source_type, source_id, priority, assignee, status, sla_due_at)
                values (?, ?, 'INSPECTION_EXCEPTION', ?, ?, ?, 'open', ?)
                returning *
                """,
            "WO-" + System.currentTimeMillis(),
            String.valueOf(exception.get("title")),
            id,
            "critical".equals(exception.get("severity")) ? "high" : "medium",
            operator,
            LocalDateTime.now().plusDays(3)
        );
        jdbcTemplate.update("update inspection_exceptions set status = 'converted', work_order_id = ?, updated_at = now() where id = ?", order.get("id"), id);
        jdbcTemplate.update(
            "insert into work_order_logs(work_order_id, action, operator_name, message) values (?, 'CREATE', ?, '巡检异常转工单')",
            order.get("id"),
            operator
        );
        return order;
    }
}
