package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.JumperUid;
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
            case "CURRENT" -> throw conflict("采用当前 UID 必须先主动查询并确认本次采样");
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
                "SUCCESS", "单端口映射已发布，等待 3.8 response");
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
    public Map<String, Object> queryHardware(Long rackId, Long dtuId, Long linkId, String operator) {
        requireRackDtu(rackId, dtuId);
        statusCommandTracker.lockDtu(dtuId);
        requireOnline(dtuId);
        String target = "all";
        if (linkId != null) {
            var link = plannedLinkMapping(rackId, linkId);
            if (!dtuId.equals(number(link.get("dtu_id")))) throw conflict("规划端口与目标 DTU 不符");
            target = text(link.get("dtu_panel_id"));
        }
        String scope = targetScope(dtuId, linkId);
        var query = commandDispatchService.dispatchDtuCommand(dtuId, "READ_PANEL_STATUS", target,
            objectMapper.createObjectNode(), operator);
        jdbcTemplate.update("insert into rack_mapping_reviews(query_id,rack_id,link_id,target_scope) values (?,?,?,?::jsonb)",
            query.get("commandId"), rackId, linkId, scope);
        return Map.of("queryId", query.get("commandId"), "status", "running");
    }

    private String targetScope(Long dtuId, Long linkId) {
        var scope = jdbcTemplate.queryForList("""
            select p.id,p.panel_id,p.address,p.device_id,d.rack_id,n.id as nms_id,n.port_count,
                   t.port_id,l.id as link_id,l.version,owner.id as owner_id
            from dtu_panels p
            left join panel_asset_ownership owner on owner.id=p.id and owner.active
            left join devices d on d.id=owner.device_id
            left join nms_patch_panels n on n.dtu_id=p.dtu_id and n.panel_code=p.panel_id and n.device_id=d.id
            left join ports t on t.device_id=d.id
            left join planned_port_links l on l.port_b_id=t.id and l.status='ACTIVE'
            where p.dtu_id=? and p.active and (?::bigint is null or l.id=?)
            order by p.id,t.id,l.id
            """, dtuId, linkId, linkId);
        if (scope.isEmpty() || scope.stream().anyMatch(row -> row.get("owner_id")==null || row.get("port_count")==null
            || row.get("address")==null)) throw conflict("DTU 实控面板、客户归属或端口数量未确认");
        return objectMapper.valueToTree(scope).toString();
    }

    private void requireOnline(Long dtuId) {
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select from dtu_controllers where id=? and not archived and online_status='ONLINE')
            """, Boolean.class, dtuId))) {
            throw conflict("DTU 离线或已归档，无法采集或下发映射");
        }
    }

    private Map<String, Object> review(Long rackId, Long dtuId, Long queryId, String operator) {
        requireRackDtu(rackId, dtuId);
        statusCommandTracker.lockDtu(dtuId);
        requireOnline(dtuId);
        var matches = jdbcTemplate.queryForList("""
            select c.status, c.dtu_code, r.review_id, r.snapshot, r.link_id, r.target_scope, c.published_at,
                   floor(extract(epoch from c.published_at::timestamptz)*1000)::bigint as issued_ms
            from rack_mapping_reviews r join commands c on c.id=r.query_id
            join dtu_controllers d on d.id=c.target_id and d.code=c.dtu_code and d.customer_id=c.customer_id
            where r.query_id=? and r.rack_id=? and c.target_id=? and c.issued_by=?
              and c.command_type='READ_PANEL_STATUS' and c.target_type='DTU'
              and (d.last_outage_at is null or d.last_outage_at<c.published_at)
              and r.consumed_at is null and c.published_at > clock_timestamp() - interval '5 minutes'
              and not exists (select from commands later where later.target_type='DTU'
                and later.target_id=c.target_id and later.id>c.id and later.command_type='READ_PANEL_STATUS')
            for update of r
            """, queryId, rackId, dtuId, operator);
        if (matches.size() != 1) throw conflict("查询已失效、已使用或与当前操作人及机柜不符，请重新采集");
        var review = matches.get(0);
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("select ?::jsonb = ?::jsonb",Boolean.class,
            review.get("target_scope").toString(), targetScope(dtuId, number(review.get("link_id"))))))
            throw conflict("配线架、机柜、规划或控制范围已变化，请重新采集");
        return review;
    }

    @Transactional
    public Map<String, Object> hardwarePreview(Long rackId, Long dtuId, Long queryId, String operator) {
        var review = review(rackId, dtuId, queryId, operator);
        statusCommandTracker.timeoutIfExpired(queryId);
        String status = jdbcTemplate.queryForObject("select status from commands where id=?", String.class, queryId);
        if (!"success".equals(status)) {
            var missing = jdbcTemplate.queryForList("""
                select panel_id from command_status_expectations where command_id=? and fulfilled_at is null order by panel_id
                """, String.class, queryId);
            var total = jdbcTemplate.queryForObject("select count(*) from command_status_expectations where command_id=?",
                Integer.class, queryId);
            return Map.of("queryId", queryId, "status", status, "missing", missing, "total", total, "message", switch (status) {
                case "timeout" -> "等待状态超时，请核对配线架在线状态与级联通信";
                case "failed" -> "DTU 查询失败，请检查设备后重新采集";
                default -> "等待全部配线架状态回包";
            });
        }
        var rows = hardwareRows(dtuId, queryId, review);
        var token = review.get("review_id");
        if (token == null) {
            token = java.util.UUID.randomUUID();
            jdbcTemplate.update("update rack_mapping_reviews set review_id=?, snapshot=?::jsonb where query_id=?",
                token, objectMapper.valueToTree(rows).toString(), queryId);
        } else {
            checkSnapshot(review, rows);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("queryId", queryId);
        result.put("reviewId", token);
        result.put("queryPublishedAt", review.get("published_at"));
        result.put("linkId", review.get("link_id"));
        result.put("status", "success");
        result.put("dtuCode", review.get("dtu_code"));
        result.put("rackId", rackId);
        result.put("dtuId", dtuId);
        result.put("ports", rows);
        result.put("outsideCurrentRackPortCount", rows.stream().filter(r -> !rackId.equals(r.get("rack_id"))).count());
        result.put("rackPortCounts", rows.stream().collect(java.util.stream.Collectors.groupingBy(
            r -> r.get("rack_id") == null ? "未上架" : r.get("rack_id").toString(), java.util.stream.Collectors.counting())));
        return result;
    }

    private void checkSnapshot(Map<String, Object> review, List<Map<String, Object>> rows) {
        // Identical periodic samples advance time and msg_id without changing the approved mapping.
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select (select jsonb_agg(value - 'mqtt_msg_id' - 'physical_payload_timestamp' order by ord)
                    from jsonb_array_elements(?::jsonb) with ordinality x(value,ord)) =
                   (select jsonb_agg(value - 'mqtt_msg_id' - 'physical_payload_timestamp' order by ord)
                    from jsonb_array_elements(?::jsonb) with ordinality x(value,ord))
            """, Boolean.class,
            review.get("snapshot").toString(), objectMapper.valueToTree(rows).toString()))) {
            throw conflict("端口状态、映射或归属已改变，请重新采集并确认");
        }
    }

    private List<Map<String, Object>> hardwareRows(Long dtuId, Long queryId, Map<String, Object> review) {
        Long linkId = number(review.get("link_id"));
        // v3 3.5 STATUS has no request ID. Use the latest panel sample in the query window, including periodic reports.
        var replies = jdbcTemplate.queryForList("""
            select e.panel_id, m.msg_id as mqtt_msg_id, m.payload::text as body, p.device_id, p.address,
                   d.rack_id, rack.name as rack_name, n.port_count, controller.panel_count, p.online
            from command_status_expectations e join commands c on c.id=e.command_id
            join dtu_controllers controller on controller.id=c.target_id
            left join lateral (
                select msg_id, payload from mqtt_messages
                where dtu_code=c.dtu_code and customer_id=c.customer_id and direction='UPLINK'
                  and message_type='STATUS' and processed_status='PROCESSED' and msg_id is not null
                  and received_at >= c.published_at and payload->'payload'->>'panel_id'=e.panel_id
                order by (payload->'payload'->'last_poll_time') desc nulls last, received_at desc, id desc limit 1
            ) m on true
            left join dtu_panels p on p.panel_id=e.panel_id and p.dtu_id=c.target_id and p.active
            left join devices d on d.id=p.device_id and d.customer_id=c.customer_id
              and d.device_type='ELECTRONIC_PATCH_PANEL'
            left join racks rack on rack.id=d.rack_id
            left join nms_patch_panels n on n.dtu_id=p.dtu_id and n.panel_code=p.panel_id and n.device_id=d.id
            where e.command_id=? and e.response_kind='PATCH_PANEL_STATUS'
            order by e.panel_id
            """, queryId);
        Integer active = jdbcTemplate.queryForObject("select count(*) from dtu_panels where dtu_id=? and active",
            Integer.class, dtuId);
        if (replies.isEmpty() || replies.size() != (linkId == null ? active : 1)) throw conflict("配线架范围变化或状态回包不完整，请重新采集");
        var rows = new java.util.ArrayList<Map<String, Object>>();
        for (var reply : replies) {
            String panel = text(reply.get("panel_id"));
            Integer count = integer(reply.get("port_count"));
            Integer panelCount = integer(reply.get("panel_count"));
            if (count == null || count <= 0 || linkId == null && panelCount != null && panelCount != active.intValue()
                || !Boolean.TRUE.equals(reply.get("online")) || reply.get("body") == null) {
                throw conflict(panel + " 离线、归属异常或回包不完整，请核对 DTU 注册与端口数");
            }
            com.fasterxml.jackson.databind.JsonNode message;
            try {
                message = objectMapper.readTree(text(reply.get("body")));
            } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                throw conflict(panel + " 状态回包无法解析");
            }
            var payload = message.path("payload");
            long sample = payload.path("last_poll_time").asLong();
            if (!payload.path("online").asBoolean() || !panel.equals(payload.path("panel_id").asText())
                || !java.util.Objects.equals(reply.get("address"), payload.path("address").asInt())
                || sample <= number(review.get("issued_ms"))
                || !com.smartpatch.panel.mqtt.MqttProtocolValidator.validPanelPoll(
                    sample, message.path("timestamp").asLong(), System.currentTimeMillis())) {
                throw conflict(panel + " 离线、身份不符或轮询时间未晚于查询，请核对设备时钟并重新采集");
            }
            var ports = payload.path("ports");
            if (!ports.isArray() || ports.size() != count) throw conflict(panel + " 端口回包数量不完整");
            var observed = new java.util.TreeMap<Integer, String>();
            for (var port : ports) {
                int no = port.path("port_id").asInt();
                if (no < 1 || no > count || observed.containsKey(no)) throw conflict(panel + " 端口号重复或超出范围");
                String uid = port.path("jumper_uid").asText(null);
                String state = port.path("status").asText();
                // v3 3.5: ILLEGAL without a UID is an empty port whose expected card is absent.
                if (("DISCONNECTED".equals(state) || "ILLEGAL".equals(state)) && port.path("jumper_uid").isNull()) observed.put(no, null);
                else if (("CONNECTED".equals(state) || "ILLEGAL".equals(state)) && uid != null
                    && JUMPER_UID.matcher(uid).matches() && !"0000000000000000".equals(uid)) observed.put(no, uid);
                else throw conflict(panel + " 端口 " + no + " 状态未知或 UID 无效，请检查 RFID 后重新采集");
            }
            var current = jdbcTemplate.queryForList("""
                select n.id,n.panel_id,n.port_no,n.expected_jumper_uid,n.mapping_version,n.applied_mapping_version,n.mapping_sync_status,
                       (select l.id from planned_port_links l join ports port on port.id=l.port_b_id
                        where l.status='ACTIVE' and port.device_id=? and port.port_id=n.port_no) as link_id,
                       n.applied_expected_jumper_uid,s.jumper_uid,s.physical_payload_timestamp,s.raw_dtu_status
                from nms_patch_panel_ports n join dtu_port_states s on s.dtu_id=n.dtu_id
                  and s.panel_id=n.panel_id and s.port_id=n.port_no
                where n.dtu_id=? and n.panel_id=? order by n.port_no for update of n,s
                """, reply.get("device_id"), dtuId, panel);
            if (current.size() != count) throw conflict(panel + " 无法完整核对本次硬件采样");
            for (var row : current) {
                int port = integer(row.get("port_no"));
                if (linkId != null && !linkId.equals(number(row.get("link_id")))) continue;
                String uid = observed.get(port);
                String expectedUid = text(row.get("expected_jumper_uid"));
                String rawStatus = text(row.get("raw_dtu_status"));
                boolean sameUid = uid == null ? expectedUid == null : JumperUid.same(expectedUid, uid);
                if (linkId != null && uid == null) throw conflict("当前端口没有有效 RFID UID，不能设为期望映射");
                if (!observed.containsKey(port) || !java.util.Objects.equals(row.get("jumper_uid"), uid)
                    || (number(row.get("physical_payload_timestamp")) == null || number(row.get("physical_payload_timestamp")) < sample)
                    || (uid == null ? !("DISCONNECTED".equals(rawStatus) || "ILLEGAL".equals(rawStatus))
                        : !("CONNECTED".equals(rawStatus) || "ILLEGAL".equals(rawStatus)))
                    || "PUBLISHED".equals(row.get("mapping_sync_status"))
                    || row.get("mapping_version") instanceof Number v && v.longValue()>0 && "PENDING".equals(row.get("mapping_sync_status"))) {
                    throw conflict(panel + " 端口 " + port + " 状态变化或仍有映射在途，请重新采集");
                }
                row.put("physical_payload_timestamp", sample);
                row.put("changed", !sameUid);
                row.put("blocked", uid != null && row.get("link_id") == null && !sameUid);
                row.put("rack_id", reply.get("rack_id"));
                row.put("rack_name", reply.get("rack_name"));
                row.put("device_id", reply.get("device_id"));
                row.put("mqtt_msg_id", reply.get("mqtt_msg_id"));
                row.put("observed_uid", uid);
                rows.add(row);
            }
        }
        if (rows.isEmpty() || (linkId == null && allMappingRows(dtuId).size() != rows.size())) throw conflict("DTU 端口范围已变化，请重新采集");
        return rows;
    }

    public record Confirmation(Long queryId, java.util.UUID reviewId, List<Long> approvedIds, boolean confirmClear,
                               List<String> panelIds) {
        public Confirmation(Long queryId, java.util.UUID reviewId, List<Long> approvedIds, boolean confirmClear) {
            this(queryId, reviewId, approvedIds, confirmClear, null);
        }
    }

    @Transactional
    public Map<String, Object> syncAllForRackDtu(Long rackId, Long dtuId, Confirmation confirmation, String operator) {
        if (confirmation == null || confirmation.queryId() == null || confirmation.reviewId() == null)
            throw conflict("请先查询 DTU 并确认本次 RFID 采样");
        var review = review(rackId, dtuId, confirmation.queryId(), operator);
        if (!confirmation.reviewId().equals(review.get("review_id")) || !"success".equals(review.get("status")))
            throw conflict("本次采样尚未确认或已失效，请重新采集");
        var rows = hardwareRows(dtuId, confirmation.queryId(), review);
        checkSnapshot(review, rows);
        var panels = confirmation.panelIds();
        var selected = rows;
        if (panels != null) {
            var available = rows.stream().map(row -> text(row.get("panel_id"))).collect(java.util.stream.Collectors.toSet());
            if (review.get("link_id") != null || panels.isEmpty() || panels.stream().distinct().count() != panels.size()
                || !available.containsAll(panels)) throw conflict("请重新选择本次采集范围内的配线架");
            selected = rows.stream().filter(row -> panels.contains(row.get("panel_id"))).toList();
        }
        if (selected.stream().anyMatch(row -> Boolean.TRUE.equals(row.get("blocked"))))
            throw conflict("未规划端口插入新标签，不能将其直接设为合法映射，请先核对规划");
        var changes = selected.stream().filter(row -> Boolean.TRUE.equals(row.get("changed")))
            .map(row -> number(row.get("id"))).toList();
        if (confirmation.approvedIds() == null || changes.size()!=confirmation.approvedIds().size()
            || !confirmation.approvedIds().containsAll(changes)) throw conflict("请逐项确认全部变更，未批准时不下发");
        if (!confirmation.confirmClear() && selected.stream().anyMatch(row -> row.get("observed_uid") == null))
            throw conflict("请明确确认空端口将清除期望约束");
        jdbcTemplate.update("update rack_mapping_reviews set consumed_at=clock_timestamp(),approved_ids=?::jsonb where query_id=?",
            objectMapper.valueToTree(changes).toString(), confirmation.queryId());
        Long linkId = number(review.get("link_id"));
        if (linkId != null) {
            var result = syncPlannedLink(rackId, linkId, "VALUE", text(rows.get(0).get("observed_uid")), operator);
            jdbcTemplate.update("update rack_mapping_reviews set sync_id=? where query_id=?",
                result.get("commandId"), confirmation.queryId());
            result.put("mappingCount", 1);
            return result;
        }
        return publishAll(rackId, dtuId, rows, confirmation.queryId(), panels, operator);
    }

    @Transactional
    public Map<String, Object> restoreSaved(Long rackId, Long dtuId, String operator) {
        requireRackDtu(rackId, dtuId);
        statusCommandTracker.lockDtu(dtuId);
        requireOnline(dtuId);
        var rows = allMappingRows(dtuId);
        if (rows.isEmpty()) throw conflict("当前 DTU 没有可恢复的期望映射");
        return publishAll(rackId, dtuId, rows, null, null, operator);
    }

    String mappingTarget(Map<String, Object> row, List<String> panels) {
        if (panels == null || panels.contains(row.get("panel_id"))) return text(row.get("observed_uid"));
        if (!"APPLIED".equals(row.get("mapping_sync_status")) || row.get("mapping_version") == null
            || !java.util.Objects.equals(row.get("mapping_version"), row.get("applied_mapping_version"))
            || !java.util.Objects.equals(row.get("expected_jumper_uid"), row.get("applied_expected_jumper_uid")))
            throw conflict("未选配线架 " + row.get("panel_id") + " 期望映射尚未确认一致，无法安全保留");
        return text(row.get("expected_jumper_uid"));
    }

    private Map<String, Object> publishAll(Long rackId, Long dtuId, List<Map<String, Object>> rows,
                                           Long queryId, List<String> panels, String operator) {
        ObjectNode params = objectMapper.createObjectNode();
        var mappings = params.putArray("mappings");
        for (Map<String, Object> row : rows) {
            ObjectNode mapping = mappings.addObject();
            mapping.put("panel_id", text(row.get("panel_id")));
            mapping.put("port_id", integer(row.get("port_no")));
            String expectedUid = normalizeUid(queryId == null ? row.get("expected_jumper_uid") : mappingTarget(row, panels), true);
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
            if (queryId != null) jdbcTemplate.update("update rack_mapping_reviews set sync_id=? where query_id=?",
                result.get("commandId"), queryId);
            payload.put("queryId", queryId);
            payload.put("mode", queryId == null ? "RESTORE" : "LIVE");
            if (panels != null) payload.put("panelIds", panels);
            payload.put("mappingCount", rows.size());
            payload.put("commandId", result.get("commandId"));
            audit(operator, "NMS_MAPPING_SYNC", "DTU", dtuId, payload, "SUCCESS", "DTU 全量映射已发布，等待 3.8 response");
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
                  and (exists(select from rack_mapping_reviews r where r.sync_id=command.id and r.rack_id=?) or exists (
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
                  ))
                """,
                commandId, rackId,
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
                       panel_port.port_id as panel_port_id
                from planned_port_links link
                join ports panel_port on panel_port.id = link.port_b_id
                join devices panel_device on panel_device.id = panel_port.device_id and panel_device.device_type = 'ELECTRONIC_PATCH_PANEL'
                join dtu_panels on dtu_panels.device_id = panel_device.id and dtu_panels.active = true
                join dtu_controllers dtu on dtu.id = dtu_panels.dtu_id and dtu.archived = false
                  and (panel_device.customer_id is null or panel_device.customer_id=dtu.customer_id)
                  and not exists(select from dtu_panels other where other.device_id=panel_device.id
                      and other.active and other.id<>dtu_panels.id)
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
            select count(*) from (
            select link.id
            from planned_port_links link
            join ports panel_port on panel_port.id = link.port_b_id
            join dtu_panels panel on panel.device_id = panel_port.device_id and panel.active = true
            where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE' and panel.dtu_id = ?
            union all
            select owner.id from panel_asset_ownership owner join devices d on d.id=owner.device_id
            where d.rack_id=? and owner.active and owner.dtu_id=?
            ) scope
            """,
            Integer.class,
            rackId, dtuId, rackId, dtuId
        );
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该 DTU 与当前机柜没有有效的实控面板或规划关联");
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
        // v3 1.2: the platform may hand over the full UID or the bare 12 digit card number.
        if (!JumperUid.isValid(normalized)) {
            throw badRequest("jumper_uid 必须是有效的非全零 12 位或 16 位大写十六进制字符串");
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
