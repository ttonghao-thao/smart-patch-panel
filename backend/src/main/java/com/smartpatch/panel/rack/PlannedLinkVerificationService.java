package com.smartpatch.panel.rack;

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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Verifies an expected switch-to-panel link from two independent signals.
 * RFID proves the panel endpoint is occupied; SNMP proves the planned switch
 * port is operational. It deliberately does not claim a precise actual pair.
 */
@Service
@RequiredArgsConstructor
public class PlannedLinkVerificationService {

    private final JdbcTemplate jdbcTemplate;
    private final RackEventPublisher rackEventPublisher;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Value("${app.link-verification.panel-stale-after:5m}")
    private Duration panelStaleAfter = Duration.ofMinutes(5);

    @Value("${app.link-verification.snmp-stale-after:5m}")
    private Duration snmpStaleAfter = Duration.ofMinutes(5);

    @Transactional
    public void request(Long linkId, String triggerSource) {
        jdbcTemplate.update(
            """
                insert into planned_link_verifications(
                    planned_link_id, rack_id, state, reason_code, verification_level,
                    trigger_source, requested_at, verified_at, attempt_count, last_error, updated_at
                )
                select id, rack_id, 'PENDING', 'AWAITING_EVIDENCE', 'NONE', ?, now(), null, 0, null, now()
                from planned_port_links where id = ? and status = 'ACTIVE'
                on conflict (planned_link_id) do update set
                    rack_id = excluded.rack_id,
                    state = 'PENDING',
                    reason_code = 'AWAITING_EVIDENCE',
                    verification_level = 'NONE',
                    trigger_source = excluded.trigger_source,
                    requested_at = now(),
                    verified_at = null,
                    attempt_count = 0,
                    last_error = null,
                    updated_at = now()
                """,
            normalizeTrigger(triggerSource),
            linkId
        );
        applicationEventPublisher.publishEvent(new PlannedLinkVerificationRequested(linkId));
        applicationEventPublisher.publishEvent(PortOverviewChanged.link("LINK_VERIFICATION_PENDING", linkId));
    }

    @Transactional
    public void requestForRack(Long rackId, Long linkId, String triggerSource) {
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from planned_port_links where id = ? and rack_id = ? and status = 'ACTIVE'",
            Integer.class,
            linkId,
            rackId
        );
        if (count == null || count != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        request(linkId, triggerSource);
    }

    @Transactional
    public Map<String, Object> verify(Long linkId, String triggerSource) {
        List<Map<String, Object>> rows = evidenceRows(linkId);
        if (rows.isEmpty()) {
            return Map.of("plannedLinkId", linkId, "state", "UNKNOWN", "reasonCode", "LINK_OR_ENDPOINT_MAPPING_INVALID");
        }
        Map<String, Object> row = rows.get(0);
        Decision decision = rows.size() == 1
            ? decide(row)
            : new Decision("UNKNOWN", "LINK_OR_ENDPOINT_MAPPING_INVALID", "NONE");
        jdbcTemplate.update(
            """
                insert into planned_link_verifications(
                    planned_link_id, rack_id, state, reason_code, verification_level,
                    panel_status, panel_jumper_uid, panel_online, panel_observed_at,
                    switch_admin_status, switch_oper_status, switch_speed_mbps, switch_mac_count, switch_observed_at,
                    trigger_source, requested_at, verified_at, attempt_count, last_error, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now(), 1, null, now())
                on conflict (planned_link_id) do update set
                    rack_id = excluded.rack_id,
                    state = excluded.state,
                    reason_code = excluded.reason_code,
                    verification_level = excluded.verification_level,
                    panel_status = excluded.panel_status,
                    panel_jumper_uid = excluded.panel_jumper_uid,
                    panel_online = excluded.panel_online,
                    panel_observed_at = excluded.panel_observed_at,
                    switch_admin_status = excluded.switch_admin_status,
                    switch_oper_status = excluded.switch_oper_status,
                    switch_speed_mbps = excluded.switch_speed_mbps,
                    switch_mac_count = excluded.switch_mac_count,
                    switch_observed_at = excluded.switch_observed_at,
                    trigger_source = excluded.trigger_source,
                    verified_at = now(),
                    attempt_count = planned_link_verifications.attempt_count + 1,
                    last_error = null,
                    updated_at = now()
                """,
            linkId,
            number(row.get("rack_id")),
            decision.state(),
            decision.reasonCode(),
            decision.level(),
            text(row.get("panel_status")),
            text(row.get("panel_jumper_uid")),
            bool(row.get("panel_online")),
            row.get("panel_observed_at"),
            text(row.get("switch_admin_status")),
            text(row.get("switch_oper_status")),
            row.get("switch_speed_mbps"),
            row.get("switch_mac_count"),
            row.get("switch_observed_at"),
            normalizeTrigger(triggerSource)
        );
        long rackId = number(row.get("rack_id"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plannedLinkId", linkId);
        result.put("rackId", rackId);
        result.put("state", decision.state());
        result.put("reasonCode", decision.reasonCode());
        result.put("verificationLevel", decision.level());
        rackEventPublisher.publish(rackId, "LINK_VERIFICATION_CHANGED", result);
        applicationEventPublisher.publishEvent(PortOverviewChanged.link("LINK_VERIFICATION_CHANGED", linkId));
        return result;
    }

    public void verifyForPanelPort(Long dtuId, String panelId, Integer panelPortId, String triggerSource) {
        if (dtuId == null || panelId == null || panelPortId == null) {
            return;
        }
        List<Long> linkIds = jdbcTemplate.queryForList(
            """
                select link.id
                from planned_port_links link
                join ports panel_port on panel_port.id = link.port_b_id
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

    public void verifyForNmsSwitch(Long nmsSwitchId, String triggerSource) {
        List<Long> linkIds = jdbcTemplate.queryForList(
            """
                select link.id
                from planned_port_links link
                join ports switch_port on switch_port.id = link.port_a_id
                join nms_switches nms_switch on nms_switch.device_id = switch_port.device_id
                where link.status = 'ACTIVE' and nms_switch.id = ?
                """,
            Long.class,
            nmsSwitchId
        );
        linkIds.forEach(id -> verify(id, triggerSource));
    }

    @Transactional
    public void recordFailure(Long linkId, RuntimeException error) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                update planned_link_verifications
                set state = 'UNKNOWN', reason_code = 'SNMP_POLL_FAILED', verification_level = 'NONE',
                    attempt_count = attempt_count + 1, verified_at = now(), last_error = left(?, 500), updated_at = now()
                where planned_link_id = ?
                returning rack_id
                """,
            error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(),
            linkId
        );
        if (rows.size() == 1) {
            long rackId = number(rows.get(0).get("rack_id"));
            rackEventPublisher.publish(rackId, "LINK_VERIFICATION_CHANGED", Map.of(
                "plannedLinkId", linkId,
                "rackId", rackId,
                "state", "UNKNOWN",
                "reasonCode", "SNMP_POLL_FAILED",
                "verificationLevel", "NONE"
            ));
            applicationEventPublisher.publishEvent(PortOverviewChanged.link("LINK_VERIFICATION_CHANGED", linkId));
        }
    }

    private List<Map<String, Object>> evidenceRows(Long linkId) {
        return jdbcTemplate.queryForList(
            """
                select link.id, link.rack_id,
                       panel_state.physical_status as panel_status,
                       panel_state.jumper_uid as panel_jumper_uid,
                       panel.online as panel_online,
                       panel_state.last_seen_at as panel_observed_at,
                       nms_switch.id as nms_switch_id,
                       nms_switch.online_status as switch_online_status,
                       switch_state.admin_status as switch_admin_status,
                       switch_state.oper_status as switch_oper_status,
                       switch_state.speed_mbps as switch_speed_mbps,
                       switch_state.mac_count as switch_mac_count,
                       switch_state.last_poll_time as switch_observed_at,
                       switch_state.device_port_id as bound_switch_port_id
                from planned_port_links link
                join ports switch_port on switch_port.id = link.port_a_id
                join ports panel_port on panel_port.id = link.port_b_id
                left join dtu_panels panel on panel.device_id = panel_port.device_id and panel.active = true
                left join dtu_port_states panel_state
                  on panel_state.dtu_id = panel.dtu_id and panel_state.panel_id = panel.panel_id
                 and panel_state.port_id = panel_port.port_id
                left join nms_switches nms_switch on nms_switch.device_id = switch_port.device_id
                left join nms_switch_ports switch_state
                  on switch_state.switch_id = nms_switch.id and switch_state.device_port_id = switch_port.id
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
        String switchAdmin = upper(row.get("switch_admin_status"));
        String switchOper = upper(row.get("switch_oper_status"));
        boolean switchBound = row.get("bound_switch_port_id") != null;
        boolean switchFresh = fresh(row.get("switch_observed_at"), snmpStaleAfter);
        boolean switchOnline = "ONLINE".equals(upper(row.get("switch_online_status")));

        if (!panelPresent) {
            return new Decision("UNKNOWN", "PANEL_EVIDENCE_MISSING", switchFresh ? "SWITCH_ONLY" : "NONE");
        }
        if (!panelOnline) {
            return new Decision("UNKNOWN", "PANEL_OFFLINE", switchFresh ? "SWITCH_ONLY" : "NONE");
        }
        if (!panelFresh) {
            return new Decision("UNKNOWN", "PANEL_EVIDENCE_STALE", switchFresh ? "SWITCH_ONLY" : "NONE");
        }
        if ("ILLEGAL".equals(panelStatus)) {
            return new Decision("ERROR", "PANEL_ILLEGAL", "PANEL_ONLY");
        }
        if ("DISCONNECTED".equals(panelStatus)) {
            return new Decision("ERROR", "PANEL_DISCONNECTED", "PANEL_ONLY");
        }
        if (!"CONNECTED".equals(panelStatus)) {
            return new Decision("UNKNOWN", "PANEL_STATUS_UNKNOWN", "PANEL_ONLY");
        }
        if (text(row.get("panel_jumper_uid")) == null) {
            return new Decision("UNKNOWN", "PANEL_JUMPER_UID_MISSING", "PANEL_ONLY");
        }
        if (!switchBound) {
            return new Decision("UNKNOWN", "SWITCH_PORT_UNBOUND", "PANEL_ONLY");
        }
        if (!switchOnline) {
            return new Decision("UNKNOWN", "SNMP_UNAVAILABLE", "PANEL_ONLY");
        }
        if (!switchFresh) {
            return new Decision("UNKNOWN", "SNMP_EVIDENCE_STALE", "PANEL_ONLY");
        }
        if ("DOWN".equals(switchAdmin)) {
            return new Decision("ERROR", "SWITCH_ADMIN_DOWN", "DUAL_SIGNAL");
        }
        if ("UP".equals(switchOper)) {
            return new Decision("CORRECT", "DUAL_SIGNAL_ACTIVE", "DUAL_SIGNAL");
        }
        if ("DOWN".equals(switchOper)) {
            return new Decision("UNKNOWN", "SWITCH_LINK_DOWN_UNCONFIRMED", "DUAL_SIGNAL");
        }
        return new Decision("UNKNOWN", "SWITCH_STATUS_UNKNOWN", "DUAL_SIGNAL");
    }

    private boolean fresh(Object value, Duration maxAge) {
        Instant observed = instant(value);
        return observed != null && !observed.isBefore(Instant.now().minus(maxAge));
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
