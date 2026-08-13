package com.smartpatch.panel.nms;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.phase2.AlertWebSocketHandler;
import com.smartpatch.panel.phase2.NotificationService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NmsAlertLifecycleService {

    private final JdbcTemplate jdbcTemplate;
    private final AlertWebSocketHandler alertWebSocketHandler;
    private final NotificationService notificationService;
    private final NmsOperationAuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> raise(
        String type,
        String severity,
        String sourceType,
        Long sourceId,
        String title,
        String content,
        String mergeKey,
        Object payload
    ) {
        String effectiveMergeKey = mergeKey == null || mergeKey.isBlank()
            ? type + ":" + sourceType + ":" + sourceId
            : mergeKey;
        List<Map<String, Object>> active = jdbcTemplate.queryForList(
            """
            select id from alerts
            where merge_key = ?
              and lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
            order by id desc
            limit 1
            """,
            effectiveMergeKey
        );
        Map<String, Object> alert;
        if (active.isEmpty()) {
            alert = create(type, severity, sourceType, sourceId, title, content, effectiveMergeKey, payload);
            notificationService.notifyActiveUsers("ALERT_CREATED", title, content);
        } else {
            alert = merge(active.get(0).get("id"), severity, title, content, payload);
            if (Boolean.TRUE.equals(alert.remove("severityEscalated"))) {
                Long alertId = ((Number) alert.get("id")).longValue();
                String message = "连续异常达到平台升级阈值，WARNING 已升级为 CRITICAL";
                jdbcTemplate.update("insert into nms_alarm_actions(alert_id, action, operator_name, message) values (?, 'ESCALATE', 'system', ?)", alertId, message);
                jdbcTemplate.update("insert into alert_events(alert_id, event_type, operator_name, message) values (?, 'ESCALATE', 'system', ?)", alertId, message);
                notificationService.notifyActiveUsers("ALERT_ESCALATED", title, message);
                auditService.log("system", "ALERT_ESCALATE", "ALERT", alertId, payload, "SUCCESS", message);
            }
        }
        broadcast(Map.of("type", "alert", "title", title, "alert", alert));
        return alert;
    }

    @Transactional
    public Map<String, Object> transition(Long id, String action, String operator, String message) {
        AlertTransition transition = transitionOf(action);
        Map<String, Object> alert = jdbcTemplate.queryForMap(
            """
            update alerts
            set lifecycle_status = ?,
                status = ?,
                handler = ?,
                handled_at = case when ? then now() else handled_at end,
                recovered_at = case when ? then now() else recovered_at end,
                closed_at = case when ? then now() else closed_at end,
                updated_at = now()
            where id = ?
            returning *
            """,
            transition.lifecycleStatus(),
            transition.legacyStatus(),
            operator,
            transition.handled(),
            transition.recovered(),
            transition.closed(),
            id
        );
        jdbcTemplate.update(
            "insert into nms_alarm_actions(alert_id, action, operator_name, message) values (?, ?, ?, ?)",
            id,
            transition.actionCode(),
            operator,
            message
        );
        jdbcTemplate.update(
            "insert into alert_events(alert_id, event_type, operator_name, message) values (?, ?, ?, ?)",
            id,
            transition.actionCode(),
            operator,
            message
        );
        auditService.log(operator, "ALERT_" + transition.actionCode(), "ALERT", id, Map.of("action", action), "SUCCESS", message);
        broadcast(Map.of("type", "alert-status", "id", id, "status", transition.lifecycleStatus()));
        return alert;
    }

    public Map<String, Object> detail(Long id) {
        return jdbcTemplate.queryForMap("select * from alerts where id = ?", id);
    }

    public List<Map<String, Object>> actions(Long id) {
        return jdbcTemplate.queryForList(
            """
            select action, operator_name, message, created_at
            from nms_alarm_actions
            where alert_id = ?
            order by created_at desc
            """,
            id
        );
    }

    private Map<String, Object> create(String type, String severity, String sourceType, Long sourceId, String title, String content, String mergeKey, Object payload) {
        String alertNo = "AL-" + System.currentTimeMillis();
        return jdbcTemplate.queryForMap(
            """
            insert into alerts(alert_no, alert_type, severity, source_type, source_id, title, content, status,
                               lifecycle_status, merge_key, occurrence_count, first_seen_at, last_seen_at, last_payload)
            values (?, ?, ?, ?, ?, ?, ?, 'unhandled', 'ACTIVE', ?, 1, now(), now(), ?::jsonb)
            returning *
            """,
            alertNo,
            type,
            severity,
            sourceType,
            sourceId,
            title,
            content,
            mergeKey,
            toJson(payload)
        );
    }

    private Map<String, Object> merge(Object id, String severity, String title, String content, Object payload) {
        Map<String, Object> before = jdbcTemplate.queryForMap("select severity, occurrence_count, first_seen_at from alerts where id = ?", id);
        boolean escalate = "warning".equalsIgnoreCase(String.valueOf(before.get("severity")))
            && "warning".equalsIgnoreCase(severity)
            && ((Number) before.getOrDefault("occurrence_count", 1)).intValue() >= 2;
        Map<String, Object> updated = new java.util.LinkedHashMap<>(jdbcTemplate.queryForMap(
            """
            update alerts
            set severity = ?,
                title = ?,
                content = ?,
                occurrence_count = occurrence_count + 1,
                last_seen_at = now(),
                last_payload = ?::jsonb,
                updated_at = now()
            where id = ?
            returning *
            """,
            escalate ? "critical" : severity,
            title,
            content,
            toJson(payload),
            id
        ));
        updated.put("severityEscalated", escalate);
        return updated;
    }

    private AlertTransition transitionOf(String action) {
        return switch (String.valueOf(action).toLowerCase()) {
            case "ack" -> new AlertTransition("ACKED", "acknowledged", "ACK", true, false, false);
            case "process", "handle" -> new AlertTransition("PROCESSING", "processing", "PROCESS", true, false, false);
            case "recover", "resolve" -> new AlertTransition("RECOVERED", "resolved", "RECOVER", true, true, false);
            case "ignore" -> new AlertTransition("IGNORED", "ignored", "IGNORE", true, false, true);
            case "close" -> new AlertTransition("CLOSED", "closed", "CLOSE", true, false, true);
            default -> throw new IllegalArgumentException("Unsupported alert action: " + action);
        };
    }

    private void broadcast(Map<String, Object> message) {
        try {
            alertWebSocketHandler.broadcast(objectMapper.writeValueAsString(message));
        } catch (JsonProcessingException e) {
            alertWebSocketHandler.broadcast("{\"type\":\"alert\"}");
        }
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    private record AlertTransition(
        String lifecycleStatus,
        String legacyStatus,
        String actionCode,
        boolean handled,
        boolean recovered,
        boolean closed
    ) {
    }
}
