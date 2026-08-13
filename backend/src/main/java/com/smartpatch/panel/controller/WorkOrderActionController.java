package com.smartpatch.panel.controller;

import com.smartpatch.panel.nms.NmsAlertLifecycleService;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class WorkOrderActionController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsAlertLifecycleService lifecycleService;

    @PostMapping("/api/alerts/{id}/to-work-order")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> alertToWorkOrder(@PathVariable Long id, @RequestParam(defaultValue = "admin") String operator) {
        Map<String, Object> alert = jdbcTemplate.queryForMap("select * from alerts where id = ?", id);
        var existing = jdbcTemplate.queryForList("select * from work_orders where alert_id = ? and source_type = 'ALERT' order by id desc limit 1", id);
        if (!existing.isEmpty()) return existing.get(0);
        Map<String, Object> order = createWorkOrder(
            String.valueOf(alert.get("title")),
            "ALERT",
            id,
            id,
            "critical".equals(alert.get("severity")) ? "high" : "medium",
            operator,
            "由告警转工单"
        );
        jdbcTemplate.update("insert into alert_events(alert_id, event_type, operator_name, message) values (?, 'TO_WORK_ORDER', ?, ?)", id, operator, "已转工单 " + order.get("order_no"));
        lifecycleService.transition(id, "process", operator, "已转工单 " + order.get("order_no") + "，告警进入处理中");
        return order;
    }

    @PostMapping("/api/work-orders/{id}/assign")
    public Map<String, Object> assign(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        String assignee = String.valueOf(payload.getOrDefault("assignee", "admin"));
        jdbcTemplate.update("update work_orders set assignee = ?, status = 'assigned', updated_at = now() where id = ?", assignee, id);
        log(id, "ASSIGN", assignee, "工单已派发给 " + assignee);
        return jdbcTemplate.queryForMap("select * from work_orders where id = ?", id);
    }

    @PostMapping("/api/work-orders/{id}/process")
    public Map<String, Object> process(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        String operator = String.valueOf(payload.getOrDefault("operator", "admin"));
        String message = String.valueOf(payload.getOrDefault("message", "工单处理中"));
        jdbcTemplate.update("update work_orders set status = 'processing', updated_at = now() where id = ?", id);
        log(id, "PROCESS", operator, message);
        return jdbcTemplate.queryForMap("select * from work_orders where id = ?", id);
    }

    @PostMapping("/api/work-orders/{id}/close")
    public Map<String, Object> close(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        String operator = String.valueOf(payload.getOrDefault("operator", "admin"));
        String result = String.valueOf(payload.getOrDefault("close_result", "已处理完成"));
        jdbcTemplate.update("update work_orders set status = 'closed', close_result = ?, updated_at = now() where id = ?", result, id);
        log(id, "CLOSE", operator, result);
        return jdbcTemplate.queryForMap("select * from work_orders where id = ?", id);
    }

    @GetMapping("/api/work-orders/{id}/logs")
    public Map<String, Object> logs(@PathVariable Long id) {
        return Map.of("records", jdbcTemplate.queryForList("select * from work_order_logs where work_order_id = ? order by id desc", id));
    }

    Map<String, Object> createWorkOrder(String title, String sourceType, Long sourceId, Long alertId, String priority, String operator, String logMessage) {
        Map<String, Object> order = jdbcTemplate.queryForMap(
            """
                insert into work_orders(order_no, title, source_type, source_id, alert_id, priority, assignee, status, sla_due_at)
                values (?, ?, ?, ?, ?, ?, ?, 'open', ?)
                returning *
                """,
            "WO-" + System.currentTimeMillis(),
            title,
            sourceType,
            sourceId,
            alertId,
            priority,
            operator,
            LocalDateTime.now().plusDays(3)
        );
        log(((Number) order.get("id")).longValue(), "CREATE", operator, logMessage);
        return order;
    }

    private void log(Long workOrderId, String action, String operator, String message) {
        jdbcTemplate.update(
            "insert into work_order_logs(work_order_id, action, operator_name, message) values (?, ?, ?, ?)",
            workOrderId,
            action,
            operator,
            message
        );
    }
}
