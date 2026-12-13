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

    public static final String ACTIVE_ALERT_FILTER = """
        lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
        and lower(status) not in ('ignored', 'resolved', 'closed')
        """;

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
        return raise(type,severity,sourceType,sourceId,title,content,mergeKey,payload,true);
    }

    @Transactional
    public Map<String,Object> raise(String type,String severity,String sourceType,Long sourceId,
                                    String title,String content,String mergeKey,Object payload,boolean publish) {
        String effectiveMergeKey = mergeKey == null || mergeKey.isBlank()
            ? type + ":" + sourceType + ":" + sourceId
            : mergeKey;
        List<Map<String, Object>> active = jdbcTemplate.queryForList(
            """
            select id, severity, occurrence_count from alerts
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
            if (sourceType!=null && java.util.Set.of("DTU","MAC_EVENT","SWITCH_PORT","PATCH_PANEL_PORT","PLANNED_LINK").contains(sourceType)) {
                int related = jdbcTemplate.update("""
                    update alerts a set parent_alert_id=r.parent_id from link_alarm_relations r
                    where a.id=r.child_id and (r.child_id=? or r.parent_id=?)
                    """,alert.get("id"),alert.get("id"));
                if (related>0 && !"DTU_OFFLINE".equals(type)) publish=false;
            }
            if (publish) notificationService.notifyActiveUsers("ALERT_CREATED", title, content, ((Number) alert.get("id")).longValue());
        } else {
            alert = merge(active.get(0).get("id"), severity, title, content, payload);
            if (alert.get("parent_alert_id")!=null && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists(select from link_alarm_relations where child_id=?)",Boolean.class,alert.get("id")))) publish=false;
            if ("warning".equalsIgnoreCase(String.valueOf(active.get(0).get("severity")))
                && "critical".equalsIgnoreCase(severity)) {
                Long alertId = ((Number) active.get(0).get("id")).longValue();
                jdbcTemplate.update("insert into alert_events(alert_id, event_type, operator_name, message) values (?, 'ESCALATED', 'system', ?)",
                    alertId, "平台规则将告警从 WARNING 升级为 CRITICAL");
                jdbcTemplate.update("insert into nms_alert_rule_hits(alert_id, rule_code, severity_before, severity_after, reason) values (?, 'REPEATED_EXCEPTION_ESCALATION', 'warning', 'critical', ?)",
                    alertId, "同一活跃告警满足连续异常升级条件");
                if (publish) notificationService.notifyActiveUsers("ALERT_ESCALATED", title, content, alertId);
            }
        }
        timeline(((Number) alert.get("id")).longValue(), "ALERT_" + (active.isEmpty() ? "CREATED" : "MERGED"), title, payload);
        if (publish) broadcast(Map.of("type", "alert", "title", title, "alert", alert));
        return alert;
    }

    @Transactional
    public Map<String, Object> transition(Long id, String action, String operator, String message) {
        AlertTransition transition = transitionOf(action);
        if (transition.recovered() && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists(select from alerts where id=? and source_type='PLANNED_LINK')",Boolean.class,id))) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,"链路主告警等待新观测自动确认恢复");
        }
        return applyTransition(id,transition,action,operator,message);
    }

    @Transactional
    public Map<String,Object> recoverObservedLink(long id,String message) {
        return applyTransition(id,transitionOf("recover"),"recover","system",message);
    }

    private Map<String,Object> applyTransition(Long id, AlertTransition transition, String action, String operator, String message) {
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
        timeline(id, "ALERT_" + transition.actionCode(), message, Map.of("operator", operator));
        if ("RECOVER".equals(transition.actionCode()) && "system".equals(operator) && alert.get("parent_alert_id")==null) {
            notificationService.notifyActiveUsers("ALERT_RECOVERED", "告警已自动恢复", message, id);
        }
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

    public List<Map<String, Object>> timeline(Long id) {
        return jdbcTemplate.queryForList(
            """
            select event_type, event_at, summary, payload_json
            from nms_timeline_entries
            where entity_type = 'ALERT' and entity_id = ?
            order by event_at asc, id asc
            """,
            id
        );
    }

    private Map<String, Object> create(String type, String severity, String sourceType, Long sourceId, String title, String content, String mergeKey, Object payload) {
        String alertNo = "AL-" + java.util.UUID.randomUUID();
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
        return jdbcTemplate.queryForMap(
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
            severity,
            title,
            content,
            toJson(payload),
            id
        );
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

    private void timeline(Long alertId, String eventType, String summary, Object payload) {
        jdbcTemplate.update(
            """
            insert into nms_timeline_entries(entity_type, entity_id, source_type, source_id, event_type, summary, payload_json)
            values ('ALERT', ?, 'ALERT_EVENT', null, ?, ?, ?::jsonb)
            """,
            alertId, eventType, summary, toJson(payload)
        );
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
