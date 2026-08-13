package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.CommandMqttService;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@RequiredArgsConstructor
public class NmsCommandDispatchService {

    private static final Set<String> LED_MODES = Set.of("OFF", "BLINK_RED", "BLINK_GREEN", "BLINK_BLUE");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final CommandMqttService commandMqttService;
    private final MqttClientConfigService mqttClientConfigService;
    private final MqttStatusCommandTracker statusCommandTracker;

    @Transactional
    public Map<String, Object> dispatchDtuCommand(Long dtuId, String commandType, String target, ObjectNode params, String operator) {
        if (dtuId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DTU id is required");
        }
        Map<String, Object> dtu = jdbcTemplate.queryForMap("select id, code, customer_id from dtu_controllers where id = ?", dtuId);
        String commandNo = "NMS-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("dtu_id", String.valueOf(dtu.get("code")));
        Object customerId = dtu.get("customer_id");
        if (customerId == null || String.valueOf(customerId).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DTU 未绑定 customer_id，不能下发 MQTT 指令");
        }
        String customerCode = String.valueOf(customerId).trim();
        if (!mqttClientConfigService.isCustomerAllowed(customerCode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DTU 绑定的 customer_id 未在 MQTT 客户端配置中启用");
        }
        payload.put("customer_id", customerCode);
        payload.put("target", target);
        payload.set("params", params == null ? objectMapper.createObjectNode() : params);
        Long commandId = insertCommand(commandNo, commandType, "DTU", dtuId, payload, operator);
        stageMappingSync(commandId, dtuId, commandType, target, params);
        statusCommandTracker.register(commandId, dtuId, commandType, target);
        Map<String, Object> publishResult = commandMqttService.publishCommand(commandId);
        markMappingPublished(commandId);
        return Map.of(
            "commandId", commandId,
            "commandNo", commandNo,
            "commandType", commandType,
            "publish", publishResult
        );
    }

    @Transactional
    public Map<String, Object> dispatchPanelPortLed(Long patchPanelId, Long portId, String ledMode, String operator) {
        String normalizedMode = ledMode == null || ledMode.isBlank() ? "BLINK_BLUE" : ledMode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!LED_MODES.contains(normalizedMode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "LED 模式必须是 OFF、BLINK_RED、BLINK_GREEN 或 BLINK_BLUE");
        }
        Map<String, Object> port = jdbcTemplate.queryForMap(
            """
            select p.id, p.panel_id, p.port_no, coalesce(p.dtu_id, pp.dtu_id) as dtu_id,
                   pp.online_status as panel_online_status, controller.online_status as dtu_online_status,
                   exists (
                       select 1 from dtu_panels panel
                       where panel.dtu_id = coalesce(p.dtu_id, pp.dtu_id)
                         and panel.panel_id = p.panel_id and panel.active = true and panel.online = true
                   ) as panel_active_online
            from nms_patch_panel_ports p
            join nms_patch_panels pp on pp.id = p.patch_panel_id
            left join dtu_controllers controller on controller.id = coalesce(p.dtu_id, pp.dtu_id) and controller.archived = false
            where p.patch_panel_id = ? and p.id = ?
            """,
            patchPanelId,
            portId
        );
        Long dtuId = number(port.get("dtu_id"));
        if (dtuId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Patch panel port is not bound to a DTU");
        }
        if (!"ONLINE".equals(port.get("dtu_online_status"))
            || !"ONLINE".equals(port.get("panel_online_status"))
            || !Boolean.TRUE.equals(port.get("panel_active_online"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "DTU 或配线架当前离线，不能下发 LED 定位指令");
        }
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", ((Number) port.get("port_no")).intValue());
        params.put("led_mode", normalizedMode);
        return dispatchDtuCommand(dtuId, "SET_PORT_LED", String.valueOf(port.get("panel_id")), params, operator);
    }

    @Transactional
    public Map<String, Object> syncRelationToDtu(Long relationId, String operator) {
        Map<String, Object> relation = jdbcTemplate.queryForMap(
            """
            select r.id,
                   r.expected_jumper_uid,
                   pp.dtu_id,
                   ppp.panel_id,
                   ppp.port_no
            from nms_port_relations r
            join nms_patch_panel_ports ppp on ppp.id = r.patch_panel_port_id
            join nms_patch_panels pp on pp.id = coalesce(r.patch_panel_id, ppp.patch_panel_id)
            where r.id = ?
            """,
            relationId
        );
        Long dtuId = number(relation.get("dtu_id"));
        if (dtuId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Relation patch panel is not bound to a DTU");
        }
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", ((Number) relation.get("port_no")).intValue());
        Object expected = relation.get("expected_jumper_uid");
        if (expected == null || String.valueOf(expected).isBlank()) {
            params.putNull("jumper_uid");
        } else {
            params.put("jumper_uid", String.valueOf(expected));
        }
        return dispatchDtuCommand(dtuId, "SYNC_PORT_MAPPING", String.valueOf(relation.get("panel_id")), params, operator);
    }

    private Long insertCommand(String commandNo, String commandType, String targetType, Long targetId, ObjectNode payload, String operator) {
        try {
            jdbcTemplate.update(
                """
                insert into commands(command_no, command_type, target_type, target_id, payload, status, issued_by, created_at, updated_at)
                values (?, ?, ?, ?, ?, 'pending', ?, now(), now())
                """,
                commandNo,
                commandType,
                targetType,
                targetId,
                objectMapper.writeValueAsString(payload),
                operator == null || operator.isBlank() ? "system" : operator
            );
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Command payload serialization failed", e);
        }
        return jdbcTemplate.queryForObject("select id from commands where command_no = ?", Long.class, commandNo);
    }

    private void stageMappingSync(Long commandId, Long dtuId, String commandType, String target, ObjectNode params) {
        if ("SYNC_PORT_MAPPING".equals(commandType)) {
            stageMappingTarget(commandId, dtuId, target, params.path("port_id").asInt(), nullableText(params, "jumper_uid"));
        } else if ("SYNC_ALL_MAPPING".equals(commandType) && params != null && params.path("mappings").isArray()) {
            for (JsonNode mapping : params.path("mappings")) {
                stageMappingTarget(
                    commandId,
                    dtuId,
                    mapping.path("panel_id").asText(),
                    mapping.path("port_id").asInt(),
                    nullableText(mapping, "jumper_uid")
                );
            }
        }
    }

    private void stageMappingTarget(Long commandId, Long dtuId, String panelId, int portNo, String expectedJumperUid) {
        Long portId = jdbcTemplate.queryForObject(
            "select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?",
            Long.class,
            dtuId,
            panelId,
            portNo
        );
        Long mappingVersion = jdbcTemplate.queryForObject(
            """
            update nms_patch_panel_ports
            set expected_jumper_uid = ?,
                pending_expected_jumper_uid = ?,
                mapping_version = mapping_version + 1,
                pending_mapping_version = mapping_version + 1,
                mapping_sync_status = 'PENDING',
                mapping_last_error_code = null,
                mapping_last_error_message = null,
                updated_at = now()
            where id = ?
            returning mapping_version
            """,
            Long.class,
            expectedJumperUid,
            expectedJumperUid,
            portId
        );
        jdbcTemplate.update(
            """
            insert into nms_mapping_sync_targets(command_id, patch_panel_port_id, expected_jumper_uid, mapping_version)
            values (?, ?, ?, ?)
            on conflict (command_id, patch_panel_port_id) do update
            set expected_jumper_uid = excluded.expected_jumper_uid,
                mapping_version = excluded.mapping_version,
                updated_at = now()
            """,
            commandId,
            portId,
            expectedJumperUid,
            mappingVersion
        );
    }

    private void markMappingPublished(Long commandId) {
        jdbcTemplate.update(
            """
            update nms_patch_panel_ports port
            set mapping_sync_status = case when port.pending_mapping_version = target.mapping_version then 'PUBLISHED' else port.mapping_sync_status end,
                mapping_last_published_at = now(),
                updated_at = now()
            from nms_mapping_sync_targets target
            where target.command_id = ?
              and target.patch_panel_port_id = port.id
            """,
            commandId
        );
    }

    private String nullableText(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }
}
