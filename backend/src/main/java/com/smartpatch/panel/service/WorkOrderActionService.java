package com.smartpatch.panel.service;

import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class WorkOrderActionService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public Map<String, Object> fromAlert(Long alertId, String operator) {
        Map<String, Object> alert;
        try {
            alert = jdbcTemplate.queryForMap("select * from alerts where id = ? for update", alertId);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found");
        }
        var existing = jdbcTemplate.queryForList("select * from work_orders where alert_id = ? order by id desc limit 1", alertId);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        Map<String, Object> order = createWorkOrder(
            String.valueOf(alert.get("title")),
            "ALERT",
            alertId,
            alertId,
            "critical".equals(alert.get("severity")) ? "high" : "medium",
            operator,
            "由告警转工单"
        );
        jdbcTemplate.update(
            "insert into alert_events(alert_id, event_type, operator_name, message) values (?, 'TO_WORK_ORDER', ?, ?)",
            alertId,
            operator,
            "已转工单 " + order.get("order_no")
        );
        return order;
    }

    @Transactional
    public Map<String, Object> assign(Long id, String assignee, String operator) {
        if (!StringUtils.hasText(assignee)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "处理人不能为空");
        }
        String normalizedAssignee = assignee.trim();
        updateRequired(
            "update work_orders set assignee = ?, status = 'assigned', updated_at = now() where id = ?",
            normalizedAssignee,
            id
        );
        log(id, "ASSIGN", operator, "工单已派发给 " + normalizedAssignee);
        return find(id);
    }

    @Transactional
    public Map<String, Object> process(Long id, String message, String operator) {
        String detail = StringUtils.hasText(message) ? message.trim() : "工单处理中";
        updateRequired("update work_orders set status = 'processing', updated_at = now() where id = ?", id);
        log(id, "PROCESS", operator, detail);
        return find(id);
    }

    @Transactional
    public Map<String, Object> close(Long id, String result, String operator) {
        String detail = StringUtils.hasText(result) ? result.trim() : "已处理完成";
        updateRequired("update work_orders set status = 'closed', close_result = ?, updated_at = now() where id = ?", detail, id);
        log(id, "CLOSE", operator, detail);
        return find(id);
    }

    public Map<String, Object> logs(Long id) {
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from work_order_logs where work_order_id = ? order by id desc", id)
        );
    }

    private Map<String, Object> createWorkOrder(
        String title,
        String sourceType,
        Long sourceId,
        Long alertId,
        String priority,
        String operator,
        String logMessage
    ) {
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

    private void updateRequired(String sql, Object... args) {
        if (jdbcTemplate.update(sql, args) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Work order not found");
        }
    }

    private Map<String, Object> find(Long id) {
        return jdbcTemplate.queryForMap("select * from work_orders where id = ?", id);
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
