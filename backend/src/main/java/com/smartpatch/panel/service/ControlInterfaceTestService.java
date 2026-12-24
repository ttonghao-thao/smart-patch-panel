package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttProtocolException;
import com.smartpatch.panel.mqtt.MqttRuntimeConfig;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
@RequiredArgsConstructor
public class ControlInterfaceTestService {

    private static final Set<String> SUPPORTED_COMMANDS = Set.of(
        "SET_PORT_LED",
        "READ_PANEL_STATUS",
        "QUERY_JUMPER_STATUS",
        "QUERY_ENV_SENSOR",
        "SYNC_PORT_MAPPING",
        "SYNC_ALL_MAPPING",
        "QUERY_DTU_STATUS",
        "REBOOT"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final NmsCommandDispatchService commandDispatchService;
    private final MqttClientConfigService mqttClientConfigService;
    private final NmsOperationAuditService operationAuditService;
    private final MqttStatusCommandTracker statusCommandTracker;

    public Map<String, Object> options() {
        MqttRuntimeConfig mqttConfig = mqttClientConfigService.current();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mqttEnabled", mqttConfig.enabled());
        result.put("rootTopic", mqttConfig.rootTopic());
        result.put("commands", List.of(
            command("SET_PORT_LED", "设置端口 LED"),
            command("READ_PANEL_STATUS", "查询配线架状态"),
            command("QUERY_JUMPER_STATUS", "查询跳线汇总"),
            command("QUERY_ENV_SENSOR", "查询环境数据"),
            command("SYNC_PORT_MAPPING", "同步单端口期望映射"),
            command("SYNC_ALL_MAPPING", "批量同步期望映射"),
            command("QUERY_DTU_STATUS", "查询 DTU 状态"),
            command("REBOOT", "重启 DTU")
        ));
        String dtuSql = """
            select id,
                   code as dtu_id,
                   customer_id,
                   online_status,
                   firmware_version,
                   last_register_at
            from dtu_controllers
            where archived = false
            """;
        List<Map<String, Object>> dtus = StringUtils.hasText(mqttConfig.customerId())
            ? jdbcTemplate.queryForList(dtuSql + " and customer_id = ? order by customer_id, code", mqttConfig.customerId())
            : jdbcTemplate.queryForList(dtuSql + " order by customer_id, code");
        result.put("dtus", dtus);
        return result;
    }

    public Map<String, Object> topology(Long dtuId) {
        Map<String, Object> dtu = requireDtu(dtuId);
        List<Map<String, Object>> panels = jdbcTemplate.queryForList(
            """
            select panel_id,
                   address,
                   position,
                   online,
                   last_seen_at
            from dtu_panels
            where dtu_id = ? and active = true
            order by position nulls last, panel_id
            """,
            dtuId
        );
        List<Map<String, Object>> panelOptions = new ArrayList<>();
        for (Map<String, Object> panel : panels) {
            String panelId = String.valueOf(panel.get("panel_id"));
            Map<String, Object> option = new LinkedHashMap<>(panel);
            option.put("ports", ports(dtuId, panelId));
            panelOptions.add(option);
        }
        return Map.of("dtu", dtu, "panels", panelOptions);
    }

    public Map<String, Object> commandStatus(Long commandId) {
        return commandStatus(commandId, false);
    }

    public Map<String, Object> commandStatusWithResponses(Long commandId) {
        return commandStatus(commandId, true);
    }

    private Map<String, Object> commandStatus(Long commandId, boolean includeResponses) {
        if (commandId == null) {
            throw badRequest("命令 ID 不能为空");
        }
        statusCommandTracker.timeoutIfExpired(commandId);
        Map<String, Object> command;
        try {
            command = jdbcTemplate.queryForMap(
                """
                select command.id,
                       command.command_no,
                       command.command_type,
                       command.status,
                       command.result_message,
                       command.error_code,
                       command.error_message,
                       command.published_at,
                       command.responded_at,
                       command.finished_at,
                       case when ? then coalesce((
                           select json_agg(json_build_object(
                               'topic', reply.topic, 'payloadText', jsonb_pretty(reply.payload)
                           ) order by reply.received_at, reply.id)
                           from (
                               select message.id, message.topic, message.payload, message.received_at
                               from command_status_expectations expectation
                               join mqtt_messages message
                                 on message.dtu_code = command.dtu_code
                                and message.customer_id = command.customer_id
                                and message.message_type = 'STATUS'
                                and message.direction = 'UPLINK'
                                and message.received_at = expectation.fulfilled_at
                                and message.msg_id = expectation.mqtt_msg_id
                               where expectation.command_id = command.id
                               union all
                               select message.id, message.topic, message.payload, message.received_at
                               from mqtt_messages message
                               where command.command_type in ('SET_PORT_LED', 'SYNC_PORT_MAPPING', 'SYNC_ALL_MAPPING', 'REBOOT')
                                 and command.status in ('success', 'failed')
                                 and message.dtu_code = command.dtu_code
                                 and message.customer_id = command.customer_id
                                 and message.message_type = 'RESPONSE'
                                 and message.direction = 'UPLINK'
                                 -- The accepted response and command completion share the processor's transaction timestamp.
                                 and message.received_at = command.responded_at
                                 and message.payload #>> '{payload,original_msg_id}' = command.mqtt_msg_id
                                 and message.payload #>> '{payload,command}' = command.command_type
                               union all
                               -- v3 4.6: the READ_PANEL_STATUS reply arrives on the panel status topic as evidence.
                               select message.id, message.topic, message.payload, message.received_at
                               from mqtt_messages message
                               where command.command_type = 'READ_PANEL_STATUS'
                                 and message.dtu_code = command.dtu_code
                                 and message.customer_id = command.customer_id
                                 and message.message_type = 'RESPONSE'
                                 and message.direction = 'UPLINK'
                                 and message.payload #>> '{payload,original_msg_id}' = command.mqtt_msg_id
                                 and message.payload #>> '{payload,command}' = 'READ_PANEL_STATUS'
                           ) reply
                       ), '[]'::json)::text end as responses
                from commands command
                where command.id = ?
                """,
                includeResponses,
                commandId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "命令不存在或已被清理", error);
        }
        List<Map<String, Object>> logs = jdbcTemplate.queryForList(
            """
            select status, message, created_at
            from command_logs
            where command_id = ?
            order by created_at asc, id asc
            """,
            commandId
        );
        String status = String.valueOf(command.get("status"));
        boolean terminal = "success".equals(status) || "failed".equals(status) || "timeout".equals(status);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("commandId", command.get("id"));
        result.put("commandNo", command.get("command_no"));
        result.put("commandType", command.get("command_type"));
        result.put("status", status);
        result.put("resultMessage", command.get("result_message"));
        result.put("errorCode", command.get("error_code"));
        result.put("errorMessage", command.get("error_message"));
        result.put("publishedAt", command.get("published_at"));
        result.put("respondedAt", command.get("responded_at"));
        result.put("finishedAt", command.get("finished_at"));
        result.put("terminal", terminal);
        result.put("logs", logs);
        if (includeResponses) {
            try {
                result.put("responses", objectMapper.readTree((String) command.get("responses")));
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("无法读取指令关联的 MQTT 回包", error);
            }
        }
        return result;
    }

    public Map<String, Object> execute(CommandRequest request, String operator) {
        if (request == null || request.dtuId() == null) {
            throw badRequest("请选择真实 DTU");
        }
        String command = normalizedCommand(request.command());
        if (!SUPPORTED_COMMANDS.contains(command)) {
            throw badRequest("本页面不支持该命令；OTA_UPGRADE 请使用固件升级菜单");
        }
        Map<String, Object> dtu = requireDtu(request.dtuId());
        ObjectNode params = request.params() == null ? objectMapper.createObjectNode() : request.params();
        CanonicalCommand canonical = canonicalCommand(request.dtuId(), command, request.target(), params);
        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("command", command);
        auditPayload.put("target", canonical.target());
        auditPayload.put("params", canonical.params());

        try {
            Map<String, Object> result = commandDispatchService.dispatchDtuCommand(
                request.dtuId(),
                command,
                canonical.target(),
                canonical.params(),
                operator
            );
            if (result.get("commandId") instanceof Number commandId) {
                jdbcTemplate.update("update commands set control_test = true where id = ?", commandId.longValue());
            }
            safeAudit(operator, dtu, auditPayload, "SUCCESS", "v3 第 4 章控制指令已发布，等待 DTU 响应");
            return result;
        } catch (MqttProtocolException error) {
            safeAudit(operator, dtu, auditPayload, "FAILED", error.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage(), error);
        } catch (RuntimeException error) {
            safeAudit(operator, dtu, auditPayload, "FAILED", error.getMessage());
            throw error;
        }
    }

    private CanonicalCommand canonicalCommand(Long dtuId, String command, String requestedTarget, ObjectNode requestedParams) {
        ObjectNode params = objectMapper.createObjectNode();
        return switch (command) {
            case "SET_PORT_LED" -> {
                String panelId = requirePanel(dtuId, requestedTarget);
                int portId = requirePort(dtuId, panelId, requestedParams.get("port_id"));
                params.put("port_id", portId);
                params.put("led_mode", requiredText(requestedParams, "led_mode", "请选择 LED 模式"));
                yield new CanonicalCommand(panelId, params);
            }
            case "READ_PANEL_STATUS" -> {
                if ("all".equals(requestedTarget)) {
                    yield new CanonicalCommand("all", params);
                }
                yield new CanonicalCommand(requirePanel(dtuId, requestedTarget), params);
            }
            case "QUERY_JUMPER_STATUS", "QUERY_ENV_SENSOR" -> new CanonicalCommand("all", params);
            case "QUERY_DTU_STATUS", "REBOOT" -> new CanonicalCommand("dtu", params);
            case "SYNC_PORT_MAPPING" -> {
                String panelId = requirePanel(dtuId, requestedTarget);
                int portId = requirePort(dtuId, panelId, requestedParams.get("port_id"));
                params.put("port_id", portId);
                putNullableText(requestedParams, params, "jumper_uid", "请提供 jumper_uid 字段，可留空以清除映射");
                yield new CanonicalCommand(panelId, params);
            }
            case "SYNC_ALL_MAPPING" -> {
                JsonNode mappings = requestedParams.get("mappings");
                if (mappings == null || !mappings.isArray() || mappings.isEmpty()) {
                    throw badRequest("请至少添加一条真实配线架端口映射");
                }
                ArrayNode canonicalMappings = params.putArray("mappings");
                for (JsonNode mapping : mappings) {
                    if (!mapping.isObject()) {
                        throw badRequest("mappings 中的每一项都必须是对象");
                    }
                    String panelId = requirePanel(dtuId, textValue(mapping.get("panel_id")));
                    int portId = requirePort(dtuId, panelId, mapping.get("port_id"));
                    ObjectNode canonicalMapping = canonicalMappings.addObject();
                    canonicalMapping.put("panel_id", panelId);
                    canonicalMapping.put("port_id", portId);
                    putNullableText(mapping, canonicalMapping, "jumper_uid", "每条 mapping 都必须提供 jumper_uid 字段，可留空以清除映射");
                }
                yield new CanonicalCommand("all", params);
            }
            default -> throw badRequest("不支持的控制命令");
        };
    }

    private Map<String, Object> requireDtu(Long dtuId) {
        if (dtuId == null) {
            throw badRequest("请选择真实 DTU");
        }
        try {
            return jdbcTemplate.queryForMap(
                """
                select id, code as dtu_id, customer_id, online_status, firmware_version, last_register_at
                from dtu_controllers
                where id = ? and archived = false
                """,
                dtuId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "所选 DTU 不存在或已归档", error);
        }
    }

    private String requirePanel(Long dtuId, String panelId) {
        String normalized = panelId == null ? "" : panelId.trim();
        if (normalized.isEmpty() || "all".equals(normalized) || "dtu".equals(normalized)) {
            throw badRequest("请选择当前 DTU 下的真实配线架");
        }
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from dtu_panels where dtu_id = ? and panel_id = ? and active = true",
            Integer.class,
            dtuId,
            normalized
        );
        if (count == null || count == 0) {
            throw badRequest("所选配线架不属于当前 DTU 或已失效");
        }
        return normalized;
    }

    private int requirePort(Long dtuId, String panelId, JsonNode portNode) {
        if (portNode == null || !portNode.isIntegralNumber() || !portNode.canConvertToInt() || portNode.asInt() <= 0) {
            throw badRequest("请选择真实配线架端口");
        }
        int portId = portNode.asInt();
        Integer count = jdbcTemplate.queryForObject(
            """
            select count(*)
            from dtu_panels panel
            where panel.dtu_id = ?
              and panel.panel_id = ?
              and panel.active = true
              and (
                    exists (select 1 from ports port where port.device_id = panel.device_id and port.port_id = ?)
                 or exists (select 1 from dtu_port_states state where state.dtu_id = panel.dtu_id and state.panel_id = panel.panel_id and state.port_id = ?)
                 or exists (select 1 from nms_patch_panel_ports nms where nms.dtu_id = panel.dtu_id and nms.panel_id = panel.panel_id and nms.port_no = ?)
              )
            """,
            Integer.class,
            dtuId,
            panelId,
            portId,
            portId,
            portId
        );
        if (count == null || count == 0) {
            throw badRequest("所选端口不是当前配线架的真实端口");
        }
        return portId;
    }

    private List<Map<String, Object>> ports(Long dtuId, String panelId) {
        Map<Integer, Map<String, Object>> merged = new LinkedHashMap<>();
        List<Map<String, Object>> assetPorts = jdbcTemplate.queryForList(
            """
            select port.port_id, port.port_name
            from dtu_panels panel
            join ports port on port.device_id = panel.device_id
            where panel.dtu_id = ? and panel.panel_id = ? and panel.active = true
            order by port.port_id
            """,
            dtuId,
            panelId
        );
        mergePorts(merged, assetPorts);
        List<Map<String, Object>> observedPorts = jdbcTemplate.queryForList(
            """
            select state.port_id,
                   coalesce(nms.port_label, 'P' || state.port_id) as port_name,
                   state.status,
                   state.jumper_uid as actual_jumper_uid,
                   nms.expected_jumper_uid,
                   state.last_seen_at
            from dtu_port_states state
            left join nms_patch_panel_ports nms
              on nms.dtu_id = state.dtu_id
             and nms.panel_id = state.panel_id
             and nms.port_no = state.port_id
            where state.dtu_id = ? and state.panel_id = ?
            order by state.port_id
            """,
            dtuId,
            panelId
        );
        mergePorts(merged, observedPorts);
        List<Map<String, Object>> nmsPorts = jdbcTemplate.queryForList(
            """
            select port_no as port_id,
                   coalesce(port_label, 'P' || port_no) as port_name,
                   status,
                   actual_jumper_uid,
                   expected_jumper_uid,
                   last_seen_at
            from nms_patch_panel_ports
            where dtu_id = ? and panel_id = ?
            order by port_no
            """,
            dtuId,
            panelId
        );
        mergePorts(merged, nmsPorts);
        return new ArrayList<>(merged.values());
    }

    private void mergePorts(Map<Integer, Map<String, Object>> target, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            Object value = row.get("port_id");
            if (!(value instanceof Number number)) {
                continue;
            }
            int portId = number.intValue();
            Map<String, Object> existing = target.computeIfAbsent(portId, ignored -> new LinkedHashMap<>());
            for (Map.Entry<String, Object> entry : row.entrySet()) {
                if (entry.getValue() != null || !existing.containsKey(entry.getKey())) {
                    existing.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    private void putNullableText(JsonNode source, ObjectNode target, String field, String message) {
        if (!source.has(field)) {
            throw badRequest(message);
        }
        JsonNode value = source.get(field);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
            target.putNull(field);
            return;
        }
        if (!value.isTextual()) {
            throw badRequest(field + " 必须是字符串或 null");
        }
        target.put(field, value.asText().trim());
    }

    private String requiredText(ObjectNode source, String field, String message) {
        JsonNode node = source.get(field);
        if (node != null && !node.isTextual()) {
            throw badRequest(field + " 必须是字符串");
        }
        String value = textValue(node);
        if (value == null || value.isBlank()) {
            throw badRequest(message);
        }
        return value.trim();
    }

    private String normalizedCommand(String command) {
        return command == null ? "" : command.trim().toUpperCase(Locale.ROOT);
    }

    private String textValue(JsonNode value) {
        return value == null || value.isNull() ? null : value.asText();
    }

    private Map<String, String> command(String value, String label) {
        return Map.of("value", value, "label", label);
    }

    private void safeAudit(String operator, Map<String, Object> dtu, Object payload, String status, String message) {
        try {
            operationAuditService.log(
                operator,
                "MQTT_CONTROL_TEST",
                "DTU",
                dtu.get("id"),
                payload,
                status,
                message
            );
        } catch (RuntimeException auditError) {
            log.error("Failed to write MQTT control test audit log: dtuId={}, status={}", dtu.get("id"), status, auditError);
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record CommandRequest(Long dtuId, String command, String target, ObjectNode params) {
    }

    private record CanonicalCommand(String target, ObjectNode params) {
    }
}
