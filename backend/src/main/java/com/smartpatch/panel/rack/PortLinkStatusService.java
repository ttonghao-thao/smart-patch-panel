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

    public PortStatusView calculate(Long portId, Long plannedLinkId, Long plannedPeerId, String verificationState, String reasonCode) {
        PortLinkState state = "DIRECT".equals(verificationState) ? PortLinkState.DIRECT : plannedPeerId == null
            ? PortLinkState.IDLE
            : verificationState == null ? PortLinkState.PENDING : PortLinkState.valueOf(verificationState);
        return new PortStatusView(portId, plannedLinkId, plannedPeerId, state, reasonCode);
    }

    public List<PortStatusView> statusesForRack(Long rackId) {
        List<Map<String, Object>> portRows = jdbcTemplate.queryForList(
            """
                select p.id
                from ports p
                join devices d on d.id = p.device_id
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
        return portRows.stream()
            .map(row -> number(row.get("id")))
            .map(portId -> calculate(
                portId,
                plannedLinkIds.get(portId),
                plannedPeers.get(portId),
                verificationStates.get(portId),
                reasonCodes.get(portId)
            ))
            .toList();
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
