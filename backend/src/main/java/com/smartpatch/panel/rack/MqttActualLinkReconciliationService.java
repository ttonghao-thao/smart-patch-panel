package com.smartpatch.panel.rack;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Builds actual rack links only when one jumper UID resolves to exactly two installed core ports. */
@Service
@RequiredArgsConstructor
public class MqttActualLinkReconciliationService {

    private final JdbcTemplate jdbcTemplate;
    private final RackEventPublisher eventPublisher;

    public void reconcilePanelPort(
        Long dtuId,
        String panelId,
        Integer panelPortId,
        String jumperUid,
        String detectedBy,
        String mqttMsgId
    ) {
        if (dtuId == null || panelId == null || panelPortId == null || panelPortId <= 0) {
            return;
        }
        List<Map<String, Object>> sourceRows = jdbcTemplate.queryForList(
            """
                select port.id as port_id, device.rack_id
                from dtu_panels panel
                join devices device on device.id = panel.device_id
                join ports port on port.device_id = device.id and port.port_id = ?
                where panel.dtu_id = ? and panel.panel_id = ? and panel.active = true
                """,
            panelPortId,
            dtuId,
            panelId
        );
        if (sourceRows.size() != 1 || sourceRows.get(0).get("rack_id") == null) {
            return;
        }
        long sourcePortId = ((Number) sourceRows.get(0).get("port_id")).longValue();
        long rackId = ((Number) sourceRows.get(0).get("rack_id")).longValue();
        if (jumperUid == null || jumperUid.isBlank()) {
            disconnectEndpoint(rackId, sourcePortId, "MQTT jumper disconnected: " + mqttMsgId);
            return;
        }
        List<Map<String, Object>> endpoints = jdbcTemplate.queryForList(
            """
                select distinct port.id as port_id
                from dtu_port_states state
                join dtu_panels panel
                  on panel.dtu_id = state.dtu_id and panel.panel_id = state.panel_id and panel.active = true
                join devices device on device.id = panel.device_id and device.rack_id = ?
                join ports port on port.device_id = device.id and port.port_id = state.port_id
                where upper(state.jumper_uid) = upper(?)
                """,
            rackId,
            jumperUid
        );
        if (endpoints.size() != 2) {
            disconnectEndpoint(rackId, sourcePortId, "MQTT jumper peer unresolved: " + mqttMsgId);
            return;
        }
        long portA = ((Number) endpoints.get(0).get("port_id")).longValue();
        long portB = ((Number) endpoints.get(1).get("port_id")).longValue();
        if (portA == portB) {
            return;
        }
        int disconnected = jdbcTemplate.update(
            """
                update actual_port_links
                set status = 'DISCONNECTED', disconnected_at = now(), updated_at = now()
                where rack_id = ? and status = 'CONNECTED'
                  and (port_a_id in (?, ?) or port_b_id in (?, ?))
                  and not ((port_a_id = ? and port_b_id = ?) or (port_a_id = ? and port_b_id = ?))
                """,
            rackId, portA, portB, portA, portB, portA, portB, portB, portA
        );
        Integer existing = jdbcTemplate.queryForObject(
            """
                select count(*) from actual_port_links
                where rack_id = ? and status = 'CONNECTED'
                  and ((port_a_id = ? and port_b_id = ?) or (port_a_id = ? and port_b_id = ?))
                """,
            Integer.class,
            rackId, portA, portB, portB, portA
        );
        String metadata = "jumper_uid=" + jumperUid + ";mqtt_msg_id=" + (mqttMsgId == null ? "" : mqttMsgId);
        if (existing != null && existing > 0) {
            jdbcTemplate.update(
                "update actual_port_links set detected_by = ?, confidence = 1, adapter_online = true, detected_at = now(), metadata = ?, updated_at = now() where rack_id = ? and status = 'CONNECTED' and ((port_a_id = ? and port_b_id = ?) or (port_a_id = ? and port_b_id = ?))",
                detectedBy, metadata, rackId, portA, portB, portB, portA
            );
        } else {
            jdbcTemplate.update(
                "insert into actual_port_links(rack_id, port_a_id, port_b_id, detected_by, confidence, adapter_online, status, detected_at, metadata) values (?, ?, ?, ?, 1, true, 'CONNECTED', now(), ?)",
                rackId, portA, portB, detectedBy, metadata
            );
        }
        if (disconnected > 0 || existing == null || existing == 0) {
            publish(rackId, portA, portB);
        }
    }

    private void disconnectEndpoint(long rackId, long portId, String reason) {
        int changed = jdbcTemplate.update(
            "update actual_port_links set status = 'DISCONNECTED', disconnected_at = now(), metadata = ?, updated_at = now() where rack_id = ? and status = 'CONNECTED' and (port_a_id = ? or port_b_id = ?)",
            reason,
            rackId,
            portId,
            portId
        );
        if (changed > 0) {
            publish(rackId, portId, null);
        }
    }

    private void publish(long rackId, long portA, Long portB) {
        eventPublisher.publish(rackId, "LINK_CHANGED", Map.of("portAId", portA, "portBId", portB == null ? "" : portB));
    }
}
