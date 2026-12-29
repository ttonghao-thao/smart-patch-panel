package com.smartpatch.panel.rack;

import com.smartpatch.panel.mqtt.JumperUid;
import com.smartpatch.panel.service.PortOverviewChanged;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlannedLinkVerificationService {

    private final JdbcTemplate jdbcTemplate;
    private final RackEventPublisher rackEventPublisher;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Value("${app.link-verification.panel-stale-after:5m}")
    private Duration panelStaleAfter = Duration.ofMinutes(5);

    @Transactional
    public void request(Long linkId, String triggerSource) {
        markPending(linkId, triggerSource, null);
        applicationEventPublisher.publishEvent(new PlannedLinkVerificationRequested(linkId));
    }

    public void awaitPanelStatus(Long linkId, Long commandId) {
        markPending(linkId, "MANUAL_REVERIFY", commandId);
    }

    private void markPending(Long linkId, String triggerSource, Long commandId) {
        jdbcTemplate.update(
            """
                insert into planned_link_verifications(
                    planned_link_id, rack_id, state, reason_code, verification_level,
                    trigger_source, query_command_id, requested_at, verified_at, attempt_count, last_error, updated_at
                )
                select id, rack_id, 'PENDING', 'AWAITING_EVIDENCE', 'NONE', ?, ?, now(), null, 0, null, now()
                from planned_port_links where id = ? and status = 'ACTIVE' and not is_passive_panel(port_b_id)
                on conflict (planned_link_id) do update set
                    rack_id = excluded.rack_id,
                    state = 'PENDING',
                    reason_code = 'AWAITING_EVIDENCE',
                    verification_level = 'NONE',
                    query_command_id = excluded.query_command_id,
                    trigger_source = excluded.trigger_source,
                    requested_at = now(),
                    verified_at = null,
                    attempt_count = 0,
                    last_error = null,
                    updated_at = now()
                """,
            normalizeTrigger(triggerSource), commandId,
            linkId
        );
        applicationEventPublisher.publishEvent(PortOverviewChanged.link("LINK_VERIFICATION_PENDING", linkId));
    }

    @Transactional
    public void verify(Long linkId, String triggerSource) {
        evaluate(linkId, triggerSource, null, null);
    }

    @Transactional
    public void completeQuery(Long commandId, List<Integer> reportedPorts, Long sampleTimestamp) {
        List<Long> links = jdbcTemplate.queryForList(
            "select planned_link_id from planned_link_verifications where query_command_id = ?",
            Long.class, commandId);
        for (Long linkId : links) {
            evaluate(linkId, "PANEL_STATUS", commandId, new PanelReply(reportedPorts, sampleTimestamp));
        }
    }

    private void evaluate(Long linkId, String triggerSource, Long completedCommand, PanelReply reply) {
        // Serialize MQTT, mapping edits, manual reads and expiry before taking a fresh snapshot.
        if (jdbcTemplate.queryForList(
            "select planned_link_id from planned_link_verifications where planned_link_id = ? for update",
            Long.class, linkId).isEmpty()) {
            return;
        }
        List<Map<String, Object>> rows = evidenceRows(linkId);
        if (rows.isEmpty()) {
            return;
        }
        Map<String, Object> row = rows.get(0);
        Decision decision = rows.size() == 1
            ? decide(row)
            : new Decision("UNKNOWN", "LINK_OR_ENDPOINT_MAPPING_INVALID", "NONE");
        if (row.get("query_command_id") != null) {
            if (completedCommand != null && completedCommand.equals(row.get("query_command_id"))) {
                if (!reply.ports().contains(row.get("port_id"))) {
                    decision = new Decision("UNKNOWN", "PANEL_QUERY_PORT_MISSING", "NONE");
                } else if (!reply.timestamp().equals(row.get("physical_payload_timestamp"))
                    || reply.timestamp() < instant(row.get("published_at")).toEpochMilli()) {
                    decision = new Decision("UNKNOWN", "PANEL_QUERY_STALE_REPLY", "NONE");
                }
            } else if ("timeout".equals(row.get("query_status"))) {
                decision = new Decision("UNKNOWN", "PANEL_QUERY_TIMEOUT", "NONE");
            } else {
                return;
            }
        } else if (completedCommand != null || awaitingNewObservation(row, decision)) {
            return;
        }
        jdbcTemplate.update(
            """
                update planned_link_verifications
                set state = ?, reason_code = ?, verification_level = ?,
                    panel_status = ?, panel_jumper_uid = ?, panel_online = ?, panel_observed_at = ?,
                    query_command_id = null, trigger_source = ?, verified_at = now(),
                    attempt_count = attempt_count + 1, last_error = null, updated_at = now()
                where planned_link_id = ?
                """,
            decision.state(),
            decision.reasonCode(),
            decision.level(),
            text(row.get("panel_status")),
            text(row.get("panel_jumper_uid")),
            bool(row.get("panel_online")),
            row.get("panel_observed_at"),
            normalizeTrigger(triggerSource), linkId
        );
        long rackId = number(row.get("rack_id"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plannedLinkId", linkId);
        result.put("rackId", rackId);
        result.put("state", decision.state());
        result.put("reasonCode", decision.reasonCode());
        result.put("verificationLevel", decision.level());
        rackEventPublisher.publishAfterCommit(rackId, "LINK_VERIFICATION_CHANGED", result);
        if (row.get("panel_rack_id") instanceof Number remote && remote.longValue()!=rackId) {
            rackEventPublisher.publishAfterCommit(remote.longValue(), "LINK_VERIFICATION_CHANGED", result);
        }
        applicationEventPublisher.publishEvent(PortOverviewChanged.link("LINK_VERIFICATION_CHANGED", linkId));
    }

    private boolean awaitingNewObservation(Map<String, Object> row, Decision decision) {
        // A mapping edit or delayed event must not reuse a sample rejected by a manual read.
        if (!"PANEL_ONLY".equals(decision.level())
            || !String.valueOf(row.get("previous_reason")).startsWith("PANEL_QUERY_")) {
            return false;
        }
        Instant sample = instant(row.get("panel_observed_at"));
        Instant previous = instant(row.get("previous_observed_at"));
        return !sample.isAfter(instant(row.get("requested_at")))
            || (previous != null && !sample.isAfter(previous));
    }

    @Transactional
    public void verifyForPanelPort(Long dtuId, String panelId, Integer panelPortId, String triggerSource) {
        if (dtuId == null || panelId == null || panelPortId == null) {
            return;
        }
        List<Long> linkIds = jdbcTemplate.queryForList(
            """
                select link.id
                from planned_port_links link
                join ports panel_port on panel_port.id = link.port_b_id and not is_passive_panel(panel_port.id)
                join dtu_panels panel on panel.device_id = panel_port.device_id and panel.active = true
                where link.status = 'ACTIVE' and panel.dtu_id = ? and panel.panel_id = ? and panel_port.port_id = ?
                """,
            Long.class,
            dtuId,
            panelId,
            panelPortId
        );
        linkIds.forEach(id -> verify(id, triggerSource));
    }

    public List<Long> linksNeedingRefresh() {
        return jdbcTemplate.queryForList(
            """
            select distinct v.planned_link_id
            from planned_link_verifications v
            join planned_port_links link on link.id = v.planned_link_id and link.status = 'ACTIVE'
            join ports p on p.id = link.port_b_id and not is_passive_panel(p.id)
            left join dtu_panels panel on panel.device_id = p.device_id and panel.active
            left join dtu_controllers dtu on dtu.id = panel.dtu_id
            left join commands cmd on cmd.id = v.query_command_id
            where (v.state = 'PENDING' and (v.query_command_id is null or cmd.status = 'timeout'))
               or (v.state <> 'PENDING' and v.reason_code <> 'LINK_OR_ENDPOINT_MAPPING_INVALID'
                   and v.panel_online is distinct from coalesce(panel.online and dtu.online_status = 'ONLINE' and not dtu.archived, false))
               or (v.verification_level = 'PANEL_ONLY' and v.panel_observed_at < now() - (? * interval '1 millisecond'))
            order by v.planned_link_id
            """, Long.class, panelStaleAfter.toMillis());
    }

    private List<Map<String, Object>> evidenceRows(Long linkId) {
        return jdbcTemplate.queryForList(
            """
                select link.id, link.rack_id,port_rack(link.port_b_id) as panel_rack_id,
                       panel_state.physical_status as panel_status,
                       panel_state.jumper_uid as panel_jumper_uid,
                       (panel.online and dtu.online_status = 'ONLINE' and not dtu.archived) as panel_online,
                       panel.id as panel_binding_id, panel_port.port_id,
                       panel_state.physical_payload_timestamp,
                       to_timestamp(panel_state.physical_payload_timestamp / 1000.0) as panel_observed_at,
                       nms.expected_jumper_uid, v.query_command_id, v.reason_code as previous_reason,
                       v.panel_observed_at as previous_observed_at, v.requested_at, cmd.status as query_status, cmd.published_at
                from planned_port_links link
                join planned_link_verifications v on v.planned_link_id = link.id
                left join commands cmd on cmd.id = v.query_command_id
                join ports panel_port on panel_port.id = link.port_b_id and not is_passive_panel(panel_port.id)
                left join dtu_panels panel on panel.device_id = panel_port.device_id and panel.active = true
                left join dtu_controllers dtu on dtu.id = panel.dtu_id
                left join dtu_port_states panel_state on panel_state.dtu_id = panel.dtu_id
                    and panel_state.panel_id = panel.panel_id and panel_state.port_id = panel_port.port_id
                left join nms_patch_panel_ports nms on nms.dtu_id = panel.dtu_id
                    and nms.panel_id = panel.panel_id and nms.port_no = panel_port.port_id
                where link.id = ? and link.status = 'ACTIVE'
                """,
            linkId
        );
    }

    Decision decide(Map<String, Object> row) {
        String panelStatus = upper(row.get("panel_status"));
        boolean panelPresent = row.get("panel_observed_at") != null;
        boolean panelFresh = fresh(row.get("panel_observed_at"), panelStaleAfter);
        boolean panelOnline = bool(row.get("panel_online"));
        if (row.get("panel_binding_id") == null) {
            return new Decision("UNKNOWN", "LINK_OR_ENDPOINT_MAPPING_INVALID", "NONE");
        }
        if (!panelPresent) {
            return new Decision("UNKNOWN", "PANEL_EVIDENCE_MISSING", "NONE");
        }
        if (!panelOnline) {
            return new Decision("UNKNOWN", "PANEL_OFFLINE", "NONE");
        }
        if (!panelFresh) {
            return new Decision("UNKNOWN", "PANEL_EVIDENCE_STALE", "NONE");
        }
        if ("DISCONNECTED".equals(panelStatus)) {
            return new Decision("ERROR", "PANEL_DISCONNECTED", "PANEL_ONLY");
        }
        if (!"CONNECTED".equals(panelStatus)) {
            return new Decision("UNKNOWN", "PANEL_STATUS_UNKNOWN", "PANEL_ONLY");
        }
        String observed = text(row.get("panel_jumper_uid"));
        if (!validUid(observed)) {
            return new Decision("UNKNOWN", "PANEL_JUMPER_UID_MISSING", "PANEL_ONLY");
        }
        String expected = text(row.get("expected_jumper_uid"));
        if (!validUid(expected)) {
            return new Decision("UNKNOWN", "PANEL_EXPECTED_UID_MISSING", "PANEL_ONLY");
        }
        // Compared by hardware card number: a 12 digit expectation matches the 16 digit report (protocol v3 1.2).
        return JumperUid.same(expected, observed)
            ? new Decision("CORRECT", "PANEL_UID_MATCH", "PANEL_ONLY")
            : new Decision("ERROR", "PANEL_UID_MISMATCH", "PANEL_ONLY");
    }

    private boolean validUid(String uid) {
        return JumperUid.isValid(uid);
    }

    private record PanelReply(List<Integer> ports, Long timestamp) {}

    private boolean fresh(Object value, Duration maxAge) {
        Instant observed = instant(value);
        Instant now = Instant.now();
        return observed != null && !observed.isAfter(now) && !observed.isBefore(now.minus(maxAge));
    }

    private Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.atZone(ZoneId.systemDefault()).toInstant();
        }
        return null;
    }

    private String normalizeTrigger(String value) {
        String normalized = value == null ? "MANUAL" : value.trim().toUpperCase();
        return normalized.isBlank() ? "MANUAL" : normalized.substring(0, Math.min(normalized.length(), 32));
    }

    private String upper(Object value) {
        String result = text(value);
        return result == null ? null : result.toUpperCase();
    }

    private String text(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return String.valueOf(value);
    }

    private boolean bool(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private long number(Object value) {
        return ((Number) value).longValue();
    }

    record Decision(String state, String reasonCode, String level) {
    }
}
