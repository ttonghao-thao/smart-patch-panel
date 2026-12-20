package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import com.smartpatch.panel.rack.RackConflictException;

/**
 * Production business entry for the DTU expected-jumper mapping lifecycle.
 * The control-interface test page remains available for protocol integration
 * testing, while this service scopes mapping writes to active rack plans.
 */
@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class NmsMappingSyncService {

    private static final Pattern JUMPER_UID = Pattern.compile("^[0-9A-F]{16}$");
    private static final String SYNC_PORT_MAPPING = "SYNC_PORT_MAPPING";
    private static final String SYNC_ALL_MAPPING = "SYNC_ALL_MAPPING";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final NmsCommandDispatchService commandDispatchService;
    private final MqttStatusCommandTracker statusCommandTracker;
    private final NmsOperationAuditService auditService;

    @Transactional
    public Map<String, Object> syncPlannedLink(Long rackId, Long linkId, String mode, String jumperUid, String operator) {
        Map<String, Object> link = plannedLinkMapping(rackId, linkId);
        String normalizedMode = mode == null || mode.isBlank() ? "CURRENT" : mode.trim().toUpperCase(Locale.ROOT);
        String expectedUid = switch (normalizedMode) {
            case "CURRENT" -> currentUid(link.get("mapping_actual_jumper_uid"));
            case "CLEAR" -> null;
            case "VALUE" -> normalizeUid(jumperUid, false);
            default -> throw badRequest("映射同步模式必须是 CURRENT、VALUE 或 CLEAR");
        };
        Long dtuId = number(link.get("dtu_id"));
        String panelId = text(link.get("dtu_panel_id"));
        Integer portNo = integer(link.get("panel_port_id"));
        requireMappingTarget(dtuId, panelId, portNo);

        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", portNo);
        if (expectedUid == null) {
            params.putNull("jumper_uid");
        } else {
            params.put("jumper_uid", expectedUid);
        }
        Map<String, Object> result;
        try {
            result = commandDispatchService.dispatchDtuCommand(dtuId, SYNC_PORT_MAPPING, panelId, params, operator);
            audit(operator, "NMS_MAPPING_SYNC", "PLANNED_PORT_LINK", linkId,
                auditPayload(normalizedMode, expectedUid, result.get("commandId")),
                "SUCCESS", "单端口映射已发布，等待 7.11 response");
        } catch (RuntimeException error) {
            audit(operator, "NMS_MAPPING_SYNC", "PLANNED_PORT_LINK", linkId,
                auditPayload(normalizedMode, expectedUid, null),
                "FAILED", error.getMessage());
            throw error;
        }
        Map<String, Object> response = new LinkedHashMap<>(result);
        response.put("rackId", rackId);
        response.put("plannedLinkId", linkId);
        response.put("mode", normalizedMode);
        response.put("expectedJumperUid", expectedUid);
        return response;
    }

    @Transactional
    public Map<String, Object> syncAllForRackDtu(Long rackId, Long dtuId, String operator) {
        requireRackDtu(rackId, dtuId);
        List<Map<String, Object>> rows = allMappingRows(dtuId);
        if (rows.isEmpty()) {
            throw conflict("该 DTU 尚无可同步的真实配线架端口映射");
        }
        ObjectNode params = objectMapper.createObjectNode();
        var mappings = params.putArray("mappings");
        for (Map<String, Object> row : rows) {
            ObjectNode mapping = mappings.addObject();
            mapping.put("panel_id", text(row.get("panel_id")));
            mapping.put("port_id", integer(row.get("port_no")));
            String expectedUid = normalizeUid(row.get("expected_jumper_uid"), true);
            if (expectedUid == null) {
                mapping.putNull("jumper_uid");
            } else {
                mapping.put("jumper_uid", expectedUid);
            }
        }
        Map<String, Object> result;
        try {
            result = commandDispatchService.dispatchDtuCommand(dtuId, SYNC_ALL_MAPPING, "all", params, operator);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("mappingCount", rows.size());
            payload.put("commandId", result.get("commandId"));
            audit(operator, "NMS_MAPPING_SYNC", "DTU", dtuId, payload, "SUCCESS", "DTU 全量映射已发布，等待 7.11 response");
        } catch (RuntimeException error) {
            audit(operator, "NMS_MAPPING_SYNC", "DTU", dtuId, Map.of("mappingCount", rows.size()), "FAILED", error.getMessage());
            throw error;
        }
        Map<String, Object> response = new LinkedHashMap<>(result);
        response.put("rackId", rackId);
        response.put("dtuId", dtuId);
        response.put("mappingCount", rows.size());
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> previewAllForRackDtu(Long rackId, Long dtuId) {
        requireRackDtu(rackId, dtuId);
        List<Map<String, Object>> rows = allMappingRows(dtuId);
        if (rows.isEmpty()) {
            throw conflict("该 DTU 尚无可同步的真实配线架端口映射");
        }
        Map<String, Object> dtu;
        try {
            dtu = jdbcTemplate.queryForMap(
                "select code, online_status from dtu_controllers where id = ? and archived = false",
                dtuId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在或已归档", error);
        }

        int expectedMappingCount = 0;
        int outsideCurrentRackPortCount = 0;
        Map<String, Map<String, Object>> panelSummaries = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String expectedUid = normalizeUid(row.get("expected_jumper_uid"), true);
            if (expectedUid != null) {
                expectedMappingCount += 1;
            }
            Long panelRackId = number(row.get("rack_id"));
            if (!rackId.equals(panelRackId)) {
                outsideCurrentRackPortCount += 1;
            }
            String panelId = text(row.get("panel_id"));
            Map<String, Object> panel = panelSummaries.computeIfAbsent(panelId, ignored -> {
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("panelId", panelId);
                summary.put("rackId", panelRackId);
                summary.put("mappingCount", 0);
                summary.put("expectedMappingCount", 0);
                summary.put("clearMappingCount", 0);
                return summary;
            });
            panel.put("mappingCount", integer(panel.get("mappingCount")) + 1);
            String countKey = expectedUid == null ? "clearMappingCount" : "expectedMappingCount";
            panel.put(countKey, integer(panel.get(countKey)) + 1);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rackId", rackId);
        result.put("dtuId", dtuId);
        result.put("dtuCode", dtu.get("code"));
        result.put("onlineStatus", dtu.get("online_status"));
        result.put("panelCount", panelSummaries.size());
        result.put("mappingCount", rows.size());
        result.put("expectedMappingCount", expectedMappingCount);
        result.put("clearMappingCount", rows.size() - expectedMappingCount);
        result.put("outsideCurrentRackPortCount", outsideCurrentRackPortCount);
        result.put("hasOutsideCurrentRackPorts", outsideCurrentRackPortCount > 0);
        result.put("rackPortCounts", rows.stream().collect(java.util.stream.Collectors.groupingBy(
            row -> row.get("rack_id")==null ? "未上架" : String.valueOf(row.get("rack_id")), java.util.stream.Collectors.counting())));
        result.put("panels", List.copyOf(panelSummaries.values()));
        return result;
    }

    public Map<String, Object> commandStatus(Long rackId, Long commandId) {
        if (commandId == null) {
            throw badRequest("命令 ID 不能为空");
        }
        statusCommandTracker.timeoutIfExpired(commandId);
        Map<String, Object> command;
        try {
            command = jdbcTemplate.queryForMap(
                """
                select id, command_no, command_type, status, result_message,
                       error_code, error_message, published_at, responded_at, finished_at
                from commands command
                where command.id = ?
                  and command.command_type in ('SYNC_PORT_MAPPING', 'SYNC_ALL_MAPPING')
                  and exists (
                    select 1
                    from nms_mapping_sync_targets target
                    join nms_patch_panel_ports nms on nms.id = target.patch_panel_port_id
                    join dtu_panels panel
                      on panel.dtu_id = nms.dtu_id
                     and panel.panel_id = nms.panel_id
                     and panel.active = true
                    join ports panel_port
                      on panel_port.device_id = panel.device_id
                     and panel_port.port_id = nms.port_no
                    join planned_port_links link
                      on link.status = 'ACTIVE'
                     and ? in (link.rack_id,port_rack(link.port_b_id))
                     and (link.port_a_id = panel_port.id or link.port_b_id = panel_port.id)
                    where target.command_id = command.id
                  )
                """,
                commandId,
                rackId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "映射同步命令不存在或已被清理", error);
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
        String status = text(command.get("status"));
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
        result.put("terminal", List.of("success", "failed", "timeout").contains(status));
        result.put("logs", logs);
        return result;
    }

    private Map<String, Object> plannedLinkMapping(Long rackId, Long linkId) {
        try {
            return jdbcTemplate.queryForMap(
                """
                select link.id, dtu.id as dtu_id, dtu_panels.panel_id as dtu_panel_id,
                       panel_port.port_id as panel_port_id,
                       panel_state.jumper_uid as mapping_actual_jumper_uid
                from planned_port_links link
                join ports panel_port on panel_port.id = link.port_b_id
                join devices panel_device on panel_device.id = panel_port.device_id
                join dtu_panels on dtu_panels.device_id = panel_device.id and dtu_panels.active = true
                join dtu_controllers dtu on dtu.id = dtu_panels.dtu_id and dtu.archived = false
                  and (panel_device.customer_id is null or panel_device.customer_id=dtu.customer_id)
                  and not exists(select from dtu_panels other where other.device_id=panel_device.id
                      and other.active and other.id<>dtu_panels.id)
                left join dtu_port_states panel_state
                  on panel_state.dtu_id = dtu_panels.dtu_id
                 and panel_state.panel_id = dtu_panels.panel_id
                 and panel_state.port_id = panel_port.port_id
                where link.id = ? and ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE'
                """,
                linkId,
                rackId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在、未绑定 DTU 或配线架已失效", error);
        }
    }

    private void requireRackDtu(Long rackId, Long dtuId) {
        Integer count = jdbcTemplate.queryForObject(
            """
            select count(*)
            from planned_port_links link
            join ports panel_port on panel_port.id = link.port_b_id
            join dtu_panels panel on panel.device_id = panel_port.device_id and panel.active = true
            where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE' and panel.dtu_id = ?
            """,
            Integer.class,
            rackId,
            dtuId
        );
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该 DTU 不属于当前机柜的活动规划链路");
        }
    }

    private List<Map<String, Object>> allMappingRows(Long dtuId) {
        var rows = jdbcTemplate.queryForList(
            """
            select nms.panel_id, nms.port_no, nms.expected_jumper_uid, panel_device.rack_id,
                   (panel_device.id is null or dtu.archived or
                       (panel_device.customer_id is not null and panel_device.customer_id<>dtu.customer_id)
                       or exists(select from dtu_panels other where other.device_id=panel.device_id
                           and other.active and other.id<>panel.id)) as unsafe_target
            from nms_patch_panel_ports nms
            join dtu_panels panel
              on panel.dtu_id = nms.dtu_id
             and panel.panel_id = nms.panel_id
             and panel.active = true
            join dtu_controllers dtu on dtu.id=panel.dtu_id
            left join devices panel_device on panel_device.id = panel.device_id
            where nms.dtu_id = ?
            order by nms.panel_id, nms.port_no
            """,
            dtuId
        );
        if (rows.stream().anyMatch(row -> Boolean.TRUE.equals(row.get("unsafe_target")))) {
            throw conflict("全量映射包含归属不明确或客户不匹配的配线架，请先核对 DTU 注册关系");
        }
        return rows;
    }

    private void requireMappingTarget(Long dtuId, String panelId, Integer portNo) {
        if (dtuId == null || !StringUtils.hasText(panelId) || portNo == null || portNo <= 0) {
            throw conflict("规划链路尚未绑定真实 DTU、配线架或端口映射");
        }
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?",
            Integer.class,
            dtuId,
            panelId,
            portNo
        );
        if (count == null || count != 1) {
            throw conflict("该配线架端口尚未完成 DTU/NMS 映射，暂不能同步期望 UID");
        }
    }

    private String normalizeUid(Object value, boolean nullable) {
        String normalized = value == null ? null : String.valueOf(value).trim().toUpperCase(Locale.ROOT);
        if (!StringUtils.hasText(normalized)) {
            if (nullable) {
                return null;
            }
            throw badRequest("jumper_uid 不能为空");
        }
        if (!JUMPER_UID.matcher(normalized).matches() || "0000000000000000".equals(normalized)) {
            throw badRequest("jumper_uid 必须是有效的非全零 16 位大写十六进制字符串");
        }
        return normalized;
    }

    private String currentUid(Object value) {
        String normalized = normalizeUid(value, true);
        if (normalized == null) {
            throw conflict("当前端口没有有效 RFID UID，不能设为期望映射");
        }
        return normalized;
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return value == null ? null : Integer.valueOf(String.valueOf(value));
    }

    private Long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return value == null ? null : Long.valueOf(String.valueOf(value));
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict(String message) {
        return new RackConflictException(message);
    }

    private Map<String, Object> auditPayload(String mode, String expectedUid, Object commandId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mode", mode);
        payload.put("expectedJumperUid", expectedUid);
        payload.put("commandId", commandId);
        return payload;
    }

    private void audit(String operator, String action, String targetType, Object targetId, Object payload, String status, String message) {
        try {
            auditService.log(operator, action, targetType, targetId, payload, status, message == null ? "映射同步失败" : message);
        } catch (RuntimeException failure) {
            log.error("Mapping audit failed action={} targetType={} targetId={} status={} exception={}",
                action, targetType, targetId, status, FailureDetails.describe(failure));
            // Audit failure must not turn a valid MQTT operation into a false dispatch failure.
        }
    }
}
