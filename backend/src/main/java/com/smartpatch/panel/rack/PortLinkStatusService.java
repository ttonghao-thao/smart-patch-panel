package com.smartpatch.panel.rack;

import com.smartpatch.panel.mqtt.JumperUid;
import com.smartpatch.panel.rack.PortStatusView.RfidDisplay;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PortLinkStatusService {

    private final JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Value("${app.link-verification.panel-stale-after:5m}")
    private java.time.Duration staleAfter = java.time.Duration.ofMinutes(5);

    private static boolean validUid(String uid) {
        return JumperUid.isValid(uid);
    }

    public static RfidDisplay display(boolean planned, boolean online, Long sample, Duration limit,
                                      String physical, String uid, String expected) {
        long now = System.currentTimeMillis();
        if (!online || sample == null || sample < now - limit.toMillis() || sample > now + 30000)
            return RfidDisplay.UNKNOWN;
        if ("CONNECTED".equals(physical))
            return planned && validUid(uid) && JumperUid.same(expected, uid)
                ? RfidDisplay.CORRECT : RfidDisplay.ILLEGAL_CONNECT;
        if ("DISCONNECTED".equals(physical) && !validUid(uid))
            return validUid(expected) ? RfidDisplay.ILLEGAL_DISCONNECT : RfidDisplay.IDLE;
        return RfidDisplay.UNKNOWN;
    }

    private static PortStatusView.Rfid rfid(Map<String, Object> row, boolean planned, Duration limit) {
        if (!"ELECTRONIC_PATCH_PANEL".equals(row.get("device_type"))) return null;
        Long sample = number(row.get("physical_payload_timestamp"));
        String uid = (String) row.get("jumper_uid");
        String expected = (String) row.get("expected_jumper_uid");
        String physical = (String) row.get("physical_status");
        boolean configured = validUid(expected);
        RfidDisplay display = display(planned, Boolean.TRUE.equals(row.get("online")), sample, limit, physical, uid, expected);
        boolean fresh = display != RfidDisplay.UNKNOWN;
        String reason = switch (display) {
            case UNKNOWN -> "EVIDENCE_UNAVAILABLE";
            case CORRECT -> "UID_MATCH";
            case IDLE -> "IDLE";
            case ILLEGAL_DISCONNECT -> "UNEXPECTED_DISCONNECT";
            case ILLEGAL_CONNECT -> !planned ? "UNPLANNED_INSERTION" : !validUid(uid) ? "UNKNOWN_TAG"
                : !configured ? "EXPECTED_UID_NOT_CONFIGURED" : "UID_MISMATCH";
        };
        String warning = switch (reason) {
            case "UNPLANNED_INSERTION" -> "未规划端口插入标签" + (configured ? "，存在残留期望" : "");
            case "UNKNOWN_TAG" -> "插入标签无法识别";
            case "EXPECTED_UID_NOT_CONFIGURED" -> "新增标签，未设置期望 UID";
            case "UID_MISMATCH" -> "实测 UID 与期望不符";
            case "UNEXPECTED_DISCONNECT" -> "非法拔出，端口已断开";
            case "EVIDENCE_UNAVAILABLE" -> "UNKNOWN".equals(physical) && sample != null
                ? "端口读数不确定，请检查 RFID 读卡及上报状态"
                : "离线、缺报或观测过期，以下为最后记录";
            default -> null;
        };
        return new PortStatusView.Rfid(uid, expected, sample, warning, reason, display, physical, fresh,
            (String) row.get("pending_expected_jumper_uid"), (String) row.get("applied_expected_jumper_uid"),
            (String) row.get("mapping_sync_status"), (String) row.get("compliance_status"),
            (String) row.get("active_alarm_type"), number(row.get("dtu_id")));
    }

    public PortStatusView calculate(Long portId, Long plannedLinkId, Long plannedPeerId, String verificationState, String reasonCode) {
        PortLinkState state = "DIRECT".equals(verificationState) ? PortLinkState.DIRECT : plannedPeerId == null
            ? PortLinkState.IDLE
            : verificationState == null ? PortLinkState.PENDING : PortLinkState.valueOf(verificationState);
        return new PortStatusView(portId, plannedLinkId, plannedPeerId, state, reasonCode);
    }

    private static final String PORT_QUERY =
            """
                select p.id, d.device_type, owner.dtu_id, observed.jumper_uid, observed.physical_payload_timestamp,
                       observed.physical_status, observed.raw_dtu_status, observed.alarm_active,
                       nms.expected_jumper_uid,nms.pending_expected_jumper_uid,nms.applied_expected_jumper_uid,
                       case when nms.mapping_version>0 then nms.mapping_sync_status end as mapping_sync_status,
                       observed.compliance_status,observed.active_alarm_type,
                       (panel.online and panel.offline_since is null and controller.online_status='ONLINE'
                         and (panel.last_success_at is null or
                              to_timestamp(observed.physical_payload_timestamp/1000.0)>=panel.last_success_at)
                         and (controller.last_outage_at is null or
                              to_timestamp(observed.physical_payload_timestamp/1000.0)>controller.last_outage_at)) as online
                from ports p
                join devices d on d.id = p.device_id
                left join panel_asset_ownership owner on owner.device_id=d.id and owner.active
                left join dtu_panels panel on panel.id=owner.id
                left join dtu_controllers controller on controller.id=owner.dtu_id
                left join dtu_port_states observed on observed.dtu_id=owner.dtu_id
                    and observed.panel_id=owner.panel_id and observed.port_id=p.port_id
                left join nms_patch_panel_ports nms on nms.dtu_id=owner.dtu_id
                    and nms.panel_id=owner.panel_id and nms.port_no=p.port_id
            """;

    // Resolve the panel end even when the request is for the switch rack.
    public static void attachRfid(JdbcTemplate jdbc, List<Map<String, Object>> links, Duration limit) {
        Long[] ids = links.stream().map(link -> number(link.get("port_b_id")))
            .filter(java.util.Objects::nonNull).distinct().toArray(Long[]::new);
        if (ids.length == 0) return;
        Map<Long, PortStatusView.Rfid> samples = new LinkedHashMap<>();
        for (var row : jdbc.queryForList(PORT_QUERY + " where p.id = any(?)", (Object) ids))
            samples.put(number(row.get("id")), rfid(row, true, limit));
        for (var link : links) {
            Long id = number(link.get("port_b_id"));
            if (id != null && samples.get(id) != null) link.put("rfid", samples.get(id));
        }
    }

    public List<PortStatusView> statusesForRack(Long rackId) {
        var portRows = jdbcTemplate.queryForList(PORT_QUERY + " where d.rack_id = ? order by p.id", rackId);
        List<Map<String, Object>> plannedRows = jdbcTemplate.queryForList(
            """
                select link.id, link.port_a_id, link.port_b_id,
                       case when link.port_b_id is null then 'DIRECT' when is_passive_panel(link.port_b_id) then 'PASSIVE' else coalesce(verification.state, 'PENDING') end as verification_state,
                       case when link.port_b_id is null or is_passive_panel(link.port_b_id) then 'NOT_APPLICABLE' else coalesce(verification.reason_code, 'AWAITING_EVIDENCE') end as reason_code
                from planned_port_links link
                left join planned_link_verifications verification on verification.planned_link_id = link.id
                where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE'
                order by link.id
                """,
            rackId
        );
        Map<Long, Long> plannedPeers = peerMap(plannedRows);
        Map<Long, Long> plannedLinkIds = new LinkedHashMap<>();
        Map<Long, String> verificationStates = new LinkedHashMap<>();
        Map<Long, String> reasonCodes = new LinkedHashMap<>();
        for (Map<String, Object> row : plannedRows) {
            Long linkId = number(row.get("id"));
            String state = String.valueOf(row.get("verification_state"));
            String reasonCode = String.valueOf(row.get("reason_code"));
            plannedLinkIds.put(number(row.get("port_a_id")), linkId);
            if (row.get("port_b_id") != null) plannedLinkIds.put(number(row.get("port_b_id")), linkId);
            verificationStates.put(number(row.get("port_a_id")), state);
            if (row.get("port_b_id") != null) verificationStates.put(number(row.get("port_b_id")), state);
            reasonCodes.put(number(row.get("port_a_id")), reasonCode);
            if (row.get("port_b_id") != null) reasonCodes.put(number(row.get("port_b_id")), reasonCode);
        }
        return portRows.stream().map(row -> {
            Long id = number(row.get("id"));
            var link = calculate(id, plannedLinkIds.get(id), plannedPeers.get(id), verificationStates.get(id), reasonCodes.get(id));
            return new PortStatusView(id, link.plannedLinkId(), link.plannedPeerId(), link.state(), link.reasonCode(), rfid(row, link.plannedLinkId() != null, staleAfter));
        }).toList();
    }

    private Map<Long, Long> peerMap(List<Map<String, Object>> rows) {
        Map<Long, Long> peers = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long portA = number(row.get("port_a_id"));
            Long portB = number(row.get("port_b_id"));
            if (portB == null) continue;
            peers.putIfAbsent(portA, portB);
            peers.putIfAbsent(portB, portA);
        }
        return peers;
    }

    private static Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
