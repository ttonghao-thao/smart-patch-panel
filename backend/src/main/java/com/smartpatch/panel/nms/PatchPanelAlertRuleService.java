package com.smartpatch.panel.nms;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.phase2.AlertService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Platform-only rules required by protocol section 5.5. They enrich, never overwrite, DTU facts. */
@Service
@RequiredArgsConstructor
public class PatchPanelAlertRuleService {

    private static final long MOVE_WINDOW_MS = 120_000L;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final AlertService alertService;
    private final NmsAlertLifecycleService lifecycleService;

    @Transactional
    public Long captureEvent(
        String customerCode, Long dtuId, String panelId, int portNo, String eventId, String mqttMsgId,
        String eventType, String jumperUid, String previousJumperUid, Long timestamp
    ) {
        Long factId = jdbcTemplate.queryForObject(
            """
            insert into nms_patch_panel_event_facts(customer_code, dtu_id, panel_id, port_no, event_id, mqtt_msg_id, event_type, jumper_uid, previous_jumper_uid, payload_timestamp)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict(customer_code, dtu_id, panel_id, event_id) do update set updated_at = now()
            returning id
            """, Long.class, customerCode, dtuId, panelId, portNo, eventId, mqttMsgId, eventType, jumperUid, previousJumperUid, timestamp);
        correlateLateEvent(factId, dtuId, panelId, portNo, timestamp, eventId, eventType);
        return factId;
    }

    @Transactional
    public Map<String, Object> enrichAlarmAndEvaluateMove(
        Map<String, Object> evidence, Long alertId, String customerCode, Long dtuId, String panelId, int portNo, Long timestamp
    ) {
        Map<String, Object> enriched = new LinkedHashMap<>(evidence);
        List<Map<String, Object>> relatedEvents = jdbcTemplate.queryForList(
            """
            select id, event_id, event_type, jumper_uid, previous_jumper_uid, payload_timestamp, received_at
            from nms_patch_panel_event_facts
            where customer_code = ? and dtu_id = ? and panel_id = ? and port_no = ?
              and (?::bigint is null or payload_timestamp between ? - 120000 and ? + 120000)
            order by payload_timestamp desc nulls last, id desc limit 10
            """, customerCode, dtuId, panelId, portNo, timestamp, timestamp, timestamp);
        enriched.put("related_events", relatedEvents);
        enriched.put("rule_window_ms", MOVE_WINDOW_MS);
        if (alertId != null) {
            recordHit(alertId, "EVENT_ALARM_CORRELATION", relatedEvents.isEmpty() ? null : number(relatedEvents.get(0).get("id")),
                List.of(portRef(dtuId, panelId, portNo)), timestamp, timestamp, enriched);
        }

        String uid = text(enriched.get("actual_jumper_uid"));
        if (uid == null) uid = text(enriched.get("expected_jumper_uid"));
        if (uid == null || timestamp == null) return enriched;
        List<Map<String, Object>> neighbours = jdbcTemplate.queryForList(
            """
            select id, dtu_id, panel_id, port_no, event_id, event_type, payload_timestamp
            from nms_patch_panel_event_facts
            where customer_code = ? and jumper_uid = ?
              and payload_timestamp between ? - ? and ? + ?
              and not (dtu_id = ? and panel_id = ? and port_no = ?)
            order by payload_timestamp desc, id desc limit 5
            """, customerCode, uid, timestamp, MOVE_WINDOW_MS, timestamp, MOVE_WINDOW_MS, dtuId, panelId, portNo);
        if (neighbours.isEmpty()) return enriched;
        Map<String, Object> other = neighbours.get(0);
        Long currentPort = patchPanelPortId(dtuId, panelId, portNo);
        Map<String, Object> moveEvidence = new LinkedHashMap<>(enriched);
        moveEvidence.put("jumper_uid", uid);
        moveEvidence.put("suspected_move_from", other);
        moveEvidence.put("suspected_move_to", Map.of("dtu_id", dtuId, "panel_id", panelId, "port_no", portNo));
        moveEvidence.put("time_window_ms", MOVE_WINDOW_MS);
        Map<String, Object> moveAlert = alertService.createAlert(
            "SUSPECTED_MOVE", "warning", "PATCH_PANEL_PORT", currentPort,
            "疑似跳线跨端口移动", "同一 jumper_uid 在相邻时间窗口内出现在不同端口，需现场核验",
            customerCode + ":MOVE:" + uid + ":" + other.get("id") + ":" + panelId + ":" + portNo, moveEvidence
        );
        recordHit(number(moveAlert.get("id")), "SUSPECTED_MOVE", number(other.get("id")),
            List.of(portRef(number(other.get("dtu_id")), text(other.get("panel_id")), ((Number) other.get("port_no")).intValue()), portRef(dtuId, panelId, portNo)),
            timestamp - MOVE_WINDOW_MS, timestamp + MOVE_WINDOW_MS, moveEvidence);
        return enriched;
    }

    @Transactional
    public void recoverWhenAppliedMappingMatches(Long dtuId, String panelId, int portNo, String actualUid, Long timestamp) {
        List<Long> portIds = jdbcTemplate.queryForList(
            """
            select id from nms_patch_panel_ports
            where dtu_id = ? and panel_id = ? and port_no = ?
              and applied_mapping_version is not null
              and applied_expected_jumper_uid is not distinct from ?
            """, Long.class, dtuId, panelId, portNo, actualUid);
        for (Long portId : portIds) {
            List<Long> alerts = jdbcTemplate.queryForList(
                """
                select id from alerts where source_type = 'PATCH_PANEL_PORT' and source_id = ?
                  and lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')
                """, Long.class, portId);
            for (Long alertId : alerts) {
                lifecycleService.transition(alertId, "recover", "system", "已应用期望映射与后续正常 STATUS 一致，平台自动恢复");
                Map<String, Object> recoveryEvidence = new LinkedHashMap<>();
                recoveryEvidence.put("actual_jumper_uid", actualUid);
                recoveryEvidence.put("reason", "applied expected mapping matched normal status");
                recordHit(alertId, "APPLIED_MAPPING_NORMAL_RECOVERY", null, List.of(portRef(dtuId, panelId, portNo)), timestamp, timestamp, recoveryEvidence);
            }
        }
    }

    private void recordHit(Long alertId, String rule, Long factId, List<Map<String, Object>> ports, Long started, Long ended, Object evidence) {
        if (alertId == null) return;
        jdbcTemplate.update(
            """
            insert into nms_alert_rule_hits(alert_id, rule_code, source_event_fact_id, participant_port_ids, window_started_at, window_ended_at, evidence)
            values (?, ?, ?, ?::jsonb, case when ?::bigint is null then null else to_timestamp(? / 1000.0) end,
                    case when ?::bigint is null then null else to_timestamp(? / 1000.0) end, ?::jsonb)
            """, alertId, rule, factId, json(ports), started, started, ended, ended, json(evidence));
    }
    private void correlateLateEvent(Long factId, Long dtuId, String panelId, int portNo, Long timestamp, String eventId, String eventType) {
        if (factId == null) return;
        List<Long> portIds = jdbcTemplate.queryForList("select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?", Long.class, dtuId, panelId, portNo);
        for (Long portId : portIds) {
            List<Long> alertIds = jdbcTemplate.queryForList(
                "select id from alerts where source_type = 'PATCH_PANEL_PORT' and source_id = ? and lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')",
                Long.class, portId);
            for (Long alertId : alertIds) {
                recordHit(alertId, "EVENT_ALARM_CORRELATION", factId, List.of(portRef(dtuId, panelId, portNo)), timestamp, timestamp,
                    Map.of("event_id", eventId, "event_type", eventType, "arrival_order", "EVENT_AFTER_ALARM"));
            }
        }
    }
    private Long patchPanelPortId(Long dtuId, String panelId, int portNo) { return jdbcTemplate.queryForObject("select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?", Long.class, dtuId, panelId, portNo); }
    private Map<String, Object> portRef(Long dtuId, String panel, int port) { return Map.of("dtu_id", dtuId, "panel_id", panel, "port_no", port); }
    private Long number(Object value) { return value instanceof Number n ? n.longValue() : null; }
    private String text(Object value) { return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value); }
    private String json(Object value) { try { return objectMapper.writeValueAsString(value); } catch (JsonProcessingException e) { return "{}"; } }
}
