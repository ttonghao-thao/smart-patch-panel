package com.smartpatch.panel.rack;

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

    private PortStatusView.Rfid rfid(Map<String, Object> row, PortStatusView link) {
        if (!"ELECTRONIC_PATCH_PANEL".equals(row.get("device_type"))) return null;
        Long sample = number(row.get("physical_payload_timestamp"));
        String uid = (String) row.get("jumper_uid");
        String expected = (String) row.get("expected_jumper_uid");
        String physical = (String) row.get("physical_status");
        boolean planned = link.plannedLinkId() != null;
        boolean configured = expected != null && !expected.isBlank();
        long age = sample == null ? Long.MAX_VALUE : System.currentTimeMillis() - sample;
        boolean fresh = Boolean.TRUE.equals(row.get("online")) && age >= -30000 && age <= staleAfter.toMillis();
        String reason;
        if (!fresh) reason = "EVIDENCE_UNAVAILABLE";
        else if ("CONNECTED".equals(physical)) {
            if (!planned) reason = "UNPLANNED_INSERTION";
            else if (uid == null || !uid.matches("[0-9A-F]{16}") || "0000000000000000".equals(uid)) reason = "UNKNOWN_TAG";
            else if (!configured) reason = "EXPECTED_UID_NOT_CONFIGURED";
            else if (!uid.equalsIgnoreCase(expected)) reason = "UID_MISMATCH";
            else if ("ILLEGAL".equals(row.get("raw_dtu_status")) || Boolean.TRUE.equals(row.get("alarm_active")))
                reason = "ILLEGAL_INSERTION";
            else reason = "UID_MATCH";
        } else if ("DISCONNECTED".equals(physical)) {
            reason = planned ? "UNEXPECTED_DISCONNECT" : configured ? "RESIDUAL_MAPPING" : "IDLE";
        } else reason = "EVIDENCE_UNAVAILABLE";
        PortLinkState display = switch (reason) {
            case "EVIDENCE_UNAVAILABLE", "RESIDUAL_MAPPING" -> PortLinkState.UNKNOWN;
            case "UID_MATCH" -> link.state() == PortLinkState.PENDING ? PortLinkState.PENDING : PortLinkState.CORRECT;
            case "IDLE" -> PortLinkState.IDLE;
            default -> PortLinkState.ERROR;
        };
        String warning = switch (reason) {
            case "UNPLANNED_INSERTION" -> "未规划端口插入标签" + (configured ? "，存在残留期望" : "");
            case "UNKNOWN_TAG" -> "插入标签无法识别";
            case "EXPECTED_UID_NOT_CONFIGURED" -> "新增标签，未设置期望 UID";
            case "UID_MISMATCH" -> "实测 UID 与期望不符";
            case "ILLEGAL_INSERTION" -> "设备报告 RFID 异常";
            case "UNEXPECTED_DISCONNECT" -> "异常拔出，端口已断开";
            case "RESIDUAL_MAPPING" -> "无规划，仍有残留期望";
            case "EVIDENCE_UNAVAILABLE" -> "离线、缺报或观测过期，以下为最后记录";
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

    public List<PortStatusView> statusesForRack(Long rackId) {
        List<Map<String, Object>> portRows = jdbcTemplate.queryForList(
            """
                select p.id, d.device_type, owner.dtu_id, observed.jumper_uid, observed.physical_payload_timestamp,
                       observed.physical_status, observed.raw_dtu_status, observed.alarm_active,
                       nms.expected_jumper_uid,nms.pending_expected_jumper_uid,nms.applied_expected_jumper_uid,
                       case when nms.mapping_version>0 then nms.mapping_sync_status end as mapping_sync_status,
                       observed.compliance_status,observed.active_alarm_type,
                       (panel.online and panel.offline_since is null and controller.online_status='ONLINE'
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
                where d.rack_id = ?
                order by p.id
                """,
            rackId
        );
        List<Map<String, Object>> plannedRows = jdbcTemplate.queryForList(
            """
                select link.id, link.port_a_id, link.port_b_id,
                       case when link.port_b_id is null then 'DIRECT' else coalesce(verification.state, 'PENDING') end as verification_state,
                       case when link.port_b_id is null then 'NOT_APPLICABLE' else coalesce(verification.reason_code, 'AWAITING_EVIDENCE') end as reason_code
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
            return new PortStatusView(id, link.plannedLinkId(), link.plannedPeerId(), link.state(), link.reasonCode(), rfid(row, link));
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

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
