package com.smartpatch.panel.rack;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PortLinkStatusService {

    private final JdbcTemplate jdbcTemplate;

    public PortStatusView calculate(Long portId, Long plannedPeerId, Long actualPeerId, boolean adapterOnline) {
        PortLinkState state;
        if (!adapterOnline) {
            state = PortLinkState.UNKNOWN;
        } else if (plannedPeerId == null && actualPeerId == null) {
            state = PortLinkState.IDLE;
        } else if (actualPeerId != null && Objects.equals(plannedPeerId, actualPeerId)) {
            state = PortLinkState.CORRECT;
        } else {
            state = PortLinkState.ERROR;
        }
        return new PortStatusView(portId, plannedPeerId, actualPeerId, adapterOnline, state);
    }

    public List<PortStatusView> statusesForRack(Long rackId) {
        List<Map<String, Object>> portRows = jdbcTemplate.queryForList(
            """
                select p.id, coalesce(panel.online, true) as adapter_online
                from ports p
                join devices d on d.id = p.device_id
                left join dtu_panels panel on panel.device_id = d.id and panel.active = true
                where d.rack_id = ?
                order by p.id
                """,
            rackId
        );
        Map<Long, Boolean> adapterStates = new HashMap<>();
        for (Map<String, Object> row : portRows) {
            adapterStates.put(number(row.get("id")), Boolean.TRUE.equals(row.get("adapter_online")));
        }
        Map<Long, Long> plannedPeers = peerMap(jdbcTemplate.queryForList(
            """
                select port_a_id, port_b_id
                from planned_port_links
                where rack_id = ? and status = 'ACTIVE'
                order by id
                """,
            rackId
        ));
        List<Map<String, Object>> actualRows = jdbcTemplate.queryForList(
            """
                select port_a_id, port_b_id, adapter_online
                from actual_port_links
                where rack_id = ? and status = 'CONNECTED'
                order by detected_at desc, id desc
                """,
            rackId
        );
        Map<Long, Long> actualPeers = peerMap(actualRows);
        for (Map<String, Object> row : actualRows) {
            boolean online = Boolean.TRUE.equals(row.get("adapter_online"));
            adapterStates.compute(number(row.get("port_a_id")), (ignored, current) -> current == null ? online : current && online);
            adapterStates.compute(number(row.get("port_b_id")), (ignored, current) -> current == null ? online : current && online);
        }
        return portRows.stream()
            .map(row -> number(row.get("id")))
            .map(portId -> calculate(
                portId,
                plannedPeers.get(portId),
                actualPeers.get(portId),
                adapterStates.getOrDefault(portId, true)
            ))
            .toList();
    }

    private Map<Long, Long> peerMap(List<Map<String, Object>> rows) {
        Map<Long, Long> peers = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long portA = number(row.get("port_a_id"));
            Long portB = number(row.get("port_b_id"));
            peers.putIfAbsent(portA, portB);
            peers.putIfAbsent(portB, portA);
        }
        return peers;
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
