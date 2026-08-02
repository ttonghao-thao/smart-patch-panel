package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.AlertService;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dynamic-events")
@RequiredArgsConstructor
public class DynamicLinkController {

    private final JdbcTemplate jdbcTemplate;
    private final AlertService alertService;

    @PostMapping("/mock")
    @Transactional
    public Map<String, Object> mockEvent(@RequestBody Map<String, Object> payload) {
        String eventType = String.valueOf(payload.getOrDefault("event_type", "CONNECT"));
        String sourceType = String.valueOf(payload.getOrDefault("source_type", "INFO_POINT"));
        Long sourceId = toLong(payload.get("source_id"));
        String sourceLabel = String.valueOf(payload.getOrDefault("source_label", sourceType + ":" + sourceId));
        String targetType = String.valueOf(payload.getOrDefault("target_type", "PORT"));
        Long targetId = toLong(payload.get("target_id"));
        String targetLabel = String.valueOf(payload.getOrDefault("target_label", targetType + ":" + targetId));

        Map<String, Object> event = jdbcTemplate.queryForMap(
            """
                insert into dynamic_link_events(event_type, source_type, source_id, source_label, target_type, target_id, target_label, dtu_id, rack_id, payload, event_time)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                returning *
                """,
            eventType,
            sourceType,
            sourceId,
            sourceLabel,
            targetType,
            targetId,
            targetLabel,
            toLong(payload.get("dtu_id")),
            toLong(payload.get("rack_id")),
            payload.toString(),
            LocalDateTime.now()
        );
        Long eventId = ((Number) event.get("id")).longValue();

        Map<String, Object> dynamicLink = upsertDynamicLink(eventType, sourceType, sourceId, sourceLabel, targetType, targetId, targetLabel, eventId);
        Map<String, Object> comparison = compare(dynamicLink, eventType);
        updatePortState(targetType, targetId, eventType, comparison);
        return Map.of("event", event, "dynamicLink", dynamicLink, "comparison", comparison);
    }

    private Map<String, Object> upsertDynamicLink(
        String eventType,
        String sourceType,
        Long sourceId,
        String sourceLabel,
        String targetType,
        Long targetId,
        String targetLabel,
        Long eventId
    ) {
        String status = "DISCONNECT".equalsIgnoreCase(eventType) ? "DISCONNECTED" : "CONNECTED";
        var existingRows = jdbcTemplate.queryForList(
            """
                select id
                from dynamic_links
                where source_type = ?
                  and source_id is not distinct from ?
                  and target_type = ?
                  and target_id is not distinct from ?
                order by id desc
                limit 1
                """,
            sourceType,
            sourceId,
            targetType,
            targetId
        );
        if (!existingRows.isEmpty()) {
            Long id = ((Number) existingRows.get(0).get("id")).longValue();
            return jdbcTemplate.queryForMap(
                """
                    update dynamic_links
                    set source_label = ?,
                        target_label = ?,
                        status = ?,
                        last_event_id = ?,
                        connected_at = case when ? = 'CONNECTED' then now() else connected_at end,
                        disconnected_at = case when ? = 'DISCONNECTED' then now() else null end,
                        updated_at = now()
                    where id = ?
                    returning *
                    """,
                sourceLabel,
                targetLabel,
                status,
                eventId,
                status,
                status,
                id
            );
        }
        return jdbcTemplate.queryForMap(
            """
                insert into dynamic_links(source_type, source_id, source_label, target_type, target_id, target_label, status, last_event_id, connected_at, disconnected_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, case when ? = 'CONNECTED' then now() end, case when ? = 'DISCONNECTED' then now() end)
                returning *
                """,
            sourceType,
            sourceId,
            sourceLabel,
            targetType,
            targetId,
            targetLabel,
            status,
            eventId,
            status,
            status
        );
    }

    private Map<String, Object> compare(Map<String, Object> dynamicLink, String eventType) {
        Long sourceId = ((Number) dynamicLink.get("source_id")).longValue();
        Long targetId = dynamicLink.get("target_id") == null ? null : ((Number) dynamicLink.get("target_id")).longValue();
        String targetLabel = Objects.toString(dynamicLink.get("target_label"), "");
        var candidates = jdbcTemplate.queryForList("select id from static_links where info_point_id = ? and status = 'ACTIVE' order by id desc", sourceId);
        var matches = jdbcTemplate.queryForList(
            """
                select sl.id
                from static_links sl
                left join static_link_nodes node on node.static_link_id = sl.id and node.node_type = 'SWITCH_PORT'
                where sl.info_point_id = ?
                  and sl.status = 'ACTIVE'
                  and (node.ref_id = ? or lower(coalesce(sl.end_label, '')) = lower(?) or lower(coalesce(node.label, '')) = lower(?))
                order by sl.id desc
                limit 1
                """,
            sourceId,
            targetId,
            targetLabel,
            targetLabel
        );
        Long staticLinkId = matches.isEmpty() ? null : ((Number) matches.get(0).get("id")).longValue();
        String illegalResult = "DISCONNECT".equalsIgnoreCase(eventType) ? "ILLEGAL_DISCONNECT" : "ILLEGAL_CONNECT";
        String result = candidates.isEmpty() ? illegalResult : staticLinkId == null ? "MISMATCH" : "MATCHED";
        String message = switch (result) {
            case "MATCHED" -> "动态链路与静态链路匹配";
            case "MISMATCH" -> "信息点存在静态链路，但目标端口不匹配";
            default -> "未找到匹配的静态链路";
        };
        Map<String, Object> comparison = jdbcTemplate.queryForMap(
            "insert into link_comparisons(static_link_id, dynamic_link_id, result_type, message) values (?, ?, ?, ?) returning *",
            staticLinkId == null && !candidates.isEmpty() ? candidates.get(0).get("id") : staticLinkId,
            dynamicLink.get("id"),
            result,
            message
        );
        if (!"MATCHED".equals(result)) {
            alertService.createAlert("ILLEGAL_PATCH", "critical", "DYNAMIC_LINK", ((Number) dynamicLink.get("id")).longValue(), "非法跳线", message);
            jdbcTemplate.update(
                """
                    insert into commands(command_no, command_type, target_type, target_id, payload, status, result_message, issued_by)
                    values (?, ?, 'DYNAMIC_LINK', ?, ?, 'pending', ?, 'system')
                    """,
                "CMD-" + System.currentTimeMillis(),
                "DISCONNECT".equalsIgnoreCase(eventType) ? "VERIFY_DISCONNECT" : "VERIFY_CONNECT",
                dynamicLink.get("id"),
                dynamicLink.toString(),
                message
            );
        }
        return comparison;
    }

    private void updatePortState(String targetType, Long targetId, String eventType, Map<String, Object> comparison) {
        if (!"PORT".equalsIgnoreCase(targetType) || targetId == null) {
            return;
        }
        String state = "MATCHED".equals(comparison.get("result_type"))
            ? ("DISCONNECT".equalsIgnoreCase(eventType) ? "FREE" : "USED")
            : "ABNORMAL";
        jdbcTemplate.update("update ports set status = ?, updated_at = now() where id = ?", state, targetId);
    }

    private Long toLong(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }
}
