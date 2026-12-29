package com.smartpatch.panel.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import org.springframework.transaction.annotation.Transactional;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read model for concrete device ports. Device-model ports only provide visual
 * position metadata. RFID verifies the planned panel endpoint; SNMP describes
 * the independently observed switch interface.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PortOverviewService {

    private static final Set<String> LED_MODES = Set.of("OFF", "BLINK_RED", "BLINK_GREEN", "BLINK_BLUE");
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final NmsCommandDispatchService commandDispatchService;
    private final ControlInterfaceTestService controlInterfaceTestService;
    private final NmsOperationAuditService operationAuditService;

    @Value("${app.port-overview.snmp-stale-after:5m}")
    private Duration snmpStaleAfter = Duration.ofMinutes(5);

    @org.springframework.beans.factory.annotation.Value("${app.link-verification.panel-stale-after:5m}")
    private java.time.Duration panelAge = java.time.Duration.ofMinutes(5);

    public Map<String, Object> options() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("buildings", jdbcTemplate.queryForList("""
            select distinct building.id, building.code, building.name
            from buildings building
            join floors floor on floor.building_id = building.id
            join rooms room on room.floor_id = floor.id and room.wiring_room = true
            join racks rack on rack.room_id = room.id
            join devices device on device.rack_id = rack.id
            where device.status = 'ACTIVE' and device.device_type <> 'DTU'
            order by building.name, building.id
            """));
        result.put("floors", jdbcTemplate.queryForList("""
            select distinct floor.id, floor.building_id as "buildingId", floor.name, floor.floor_no as "floorNo"
            from floors floor
            join rooms room on room.floor_id = floor.id and room.wiring_room = true
            join racks rack on rack.room_id = room.id
            join devices device on device.rack_id = rack.id
            where device.status = 'ACTIVE' and device.device_type <> 'DTU'
            order by floor.building_id, floor.floor_no, floor.id
            """));
        result.put("rooms", jdbcTemplate.queryForList("""
            select distinct room.id, room.floor_id as "floorId", room.code, room.name
            from rooms room
            join racks rack on rack.room_id = room.id
            join devices device on device.rack_id = rack.id
            where room.wiring_room = true and device.status = 'ACTIVE' and device.device_type <> 'DTU'
            order by room.floor_id, room.code, room.id
            """));
        result.put("racks", jdbcTemplate.queryForList("""
            select rack.id, rack.room_id as "roomId", rack.code, rack.name
            from racks rack
            join devices device on device.rack_id = rack.id
            where device.status = 'ACTIVE' and device.device_type <> 'DTU'
            group by rack.id, rack.room_id, rack.code, rack.name, rack.display_order
            order by rack.room_id, rack.display_order, rack.id
            """));
        result.put("models", jdbcTemplate.queryForList("""
            select distinct model.id, model.model_code as "modelCode", model.device_category as "deviceType"
            from device_models model
            join devices device on device.model_id = model.id and device.status = 'ACTIVE' and device.device_type <> 'DTU'
            order by model.device_category, model.model_code
            """));
        result.put("deviceTypes", jdbcTemplate.queryForList("""
            select code as value, name as label from device_types where code <> 'DTU' order by sort_order, id
            """));
        result.put("states", List.of(
            Map.of("value", "CORRECT", "label", "正确连接"),
            Map.of("value", "ILLEGAL_CONNECT", "label", "非法插入"),
            Map.of("value", "ILLEGAL_DISCONNECT", "label", "非法拔出"),
            Map.of("value", "ERROR", "label", "错误"),
            Map.of("value", "UNKNOWN", "label", "未知"),
            Map.of("value", "PENDING", "label", "核验中"),
            Map.of("value", "PASSIVE", "label", "普通配线架"),
            Map.of("value", "DIRECT", "label", "直连信息点"),
            Map.of("value", "IDLE", "label", "空闲")
        ));
        return result;
    }

    public Map<String, Object> overview(OverviewFilter filter) {
        OverviewFilter effectiveFilter = filter == null ? new OverviewFilter() : filter;
        List<Map<String, Object>> ports = queryPorts(effectiveFilter, null);
        return overviewFromPorts(ports, effectiveFilter);
    }

    public Map<String, Object> navigation(OverviewFilter filter) {
        Map<String, Object> overview = overview(filter);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> devices = (List<Map<String, Object>>) overview.get("devices");
        Map<Long, List<Map<String, Object>>> plannedDtuRelations = plannedDtuRelations(devices);
        List<Map<String, Object>> navigation = devices.stream().map(device -> {
            Map<String, Object> item = new LinkedHashMap<>(device);
            item.remove("ports");
            if ("SWITCH".equals(item.get("deviceType"))) {
                item.put("plannedDtuRelations", plannedDtuRelations.getOrDefault(number(item.get("deviceDbId")), List.of()));
            }
            return item;
        }).toList();
        Map<String, Object> result = new LinkedHashMap<>(overview);
        result.put("devices", navigation);
        return result;
    }

    private Map<Long, List<Map<String, Object>>> plannedDtuRelations(List<Map<String, Object>> devices) {
        List<Long> switchIds = devices.stream()
            .filter(device -> "SWITCH".equals(device.get("deviceType")))
            .map(device -> number(device.get("deviceDbId")))
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
        if (switchIds.isEmpty()) {
            return Map.of();
        }

        String placeholders = switchIds.stream().map(ignored -> "?").collect(Collectors.joining(", "));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
            with active_endpoints as (
                select link.id as link_id,
                       case when device_a.device_type = 'SWITCH' then link.port_a_id else link.port_b_id end as switch_port_id,
                       case when device_a.device_type = 'ELECTRONIC_PATCH_PANEL' then link.port_a_id else link.port_b_id end as panel_port_id
                from planned_port_links link
                join ports port_a on port_a.id = link.port_a_id
                join devices device_a on device_a.id = port_a.device_id
                join ports port_b on port_b.id = link.port_b_id
                join devices device_b on device_b.id = port_b.device_id
                where link.status = 'ACTIVE'
                  and ((device_a.device_type = 'SWITCH' and device_b.device_type = 'ELECTRONIC_PATCH_PANEL')
                    or (device_b.device_type = 'SWITCH' and device_a.device_type = 'ELECTRONIC_PATCH_PANEL'))
            )
            select switch_port.device_id as "switchDeviceId",
                   controller.id as "dtuControllerId", controller.code as "dtuCode",
                   controller.customer_id as "customerId",
                   count(distinct panel_port.device_id) as "panelDeviceCount",
                   count(distinct endpoint.link_id) as "activeLinkCount",
                   count(distinct endpoint.link_id) filter (where verification.state = 'CORRECT') as "correctCount",
                   count(distinct endpoint.link_id) filter (where verification.state = 'ERROR') as "errorCount",
                   count(distinct endpoint.link_id) filter (where verification.state = 'UNKNOWN') as "unknownCount",
                   count(distinct endpoint.link_id) filter (where coalesce(verification.state, 'PENDING') = 'PENDING') as "pendingCount"
            from active_endpoints endpoint
            join ports switch_port on switch_port.id = endpoint.switch_port_id
            join ports panel_port on panel_port.id = endpoint.panel_port_id
            join panel_asset_ownership panel on panel.device_id = panel_port.device_id
            join dtu_controllers controller on controller.id = panel.dtu_id and controller.archived = false
            left join planned_link_verifications verification on verification.planned_link_id = endpoint.link_id
            where switch_port.device_id in (%s)
            group by switch_port.device_id, controller.id, controller.code, controller.customer_id
            order by switch_port.device_id, controller.customer_id, controller.code, controller.id
            """.formatted(placeholders), switchIds.toArray());

        Map<Long, List<Map<String, Object>>> relations = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> relation = new LinkedHashMap<>();
            relation.put("dtuControllerId", row.get("dtuControllerId"));
            relation.put("dtuCode", row.get("dtuCode"));
            relation.put("customerId", row.get("customerId"));
            relation.put("panelDeviceCount", row.get("panelDeviceCount"));
            relation.put("activeLinkCount", row.get("activeLinkCount"));
            relation.put("verificationSummary", Map.of(
                "correct", row.get("correctCount"),
                "error", row.get("errorCount"),
                "unknown", row.get("unknownCount"),
                "pending", row.get("pendingCount")
            ));
            relations.computeIfAbsent(number(row.get("switchDeviceId")), ignored -> new ArrayList<>()).add(relation);
        }
        return relations;
    }

    public Map<String, Object> device(Long deviceId) {
        if (deviceId == null) {
            throw badRequest("设备 ID 不能为空");
        }
        List<Map<String, Object>> rows = queryPorts(new OverviewFilter(), deviceId).stream()
            .map(this::enrichState)
            .toList();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "具体设备或设备端口不存在");
        }
        Map<String, Object> device = deviceView(rows.get(0));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ports = (List<Map<String, Object>>) device.get("ports");
        rows.stream().filter(row -> row.get("id") != null).forEach(ports::add);
        finishDeviceView(device);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("device", device);
        result.put("refreshedAt", Timestamp.from(Instant.now()));
        return result;
    }

    private Map<String, Object> overviewFromPorts(List<Map<String, Object>> ports, OverviewFilter filter) {
        String keyword = filter == null ? null : normalizeKeyword(filter.keyword());
        String stateFilter = filter == null ? null : normalizeUpper(filter.state());
        boolean abnormalOnly = filter != null && Boolean.TRUE.equals(filter.abnormalOnly());

        List<Map<String, Object>> matching = ports.stream()
            .map(row -> row.get("id") == null ? row : enrichState(row))
            .filter(port -> matchesKeyword(port, keyword))
            .filter(port -> !StringUtils.hasText(stateFilter) || stateFilter.equals(port.get("state")))
            .filter(port -> !abnormalOnly || Set.of("ERROR", "UNKNOWN", "ILLEGAL_CONNECT", "ILLEGAL_DISCONNECT").contains(String.valueOf(port.get("state"))))
            .toList();

        Map<Long, Map<String, Object>> devices = new LinkedHashMap<>();
        for (Map<String, Object> port : matching) {
            Long deviceDbId = number(port.get("deviceDbId"));
            Map<String, Object> device = devices.computeIfAbsent(deviceDbId, ignored -> deviceView(port));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> devicePorts = (List<Map<String, Object>>) device.get("ports");
            if (port.get("id") != null) devicePorts.add(port);
        }
        devices.values().forEach(this::finishDeviceView);
        List<Map<String, Object>> visible = matching.stream().filter(row -> row.get("id") != null).toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("passivePanels", devices.values().stream().filter(device -> "PASSIVE_PATCH_PANEL".equals(device.get("deviceType"))).count());
        summary.put("patchPanels", devices.values().stream().filter(device -> "ELECTRONIC_PATCH_PANEL".equals(device.get("deviceType"))).count());
        summary.put("switches", devices.values().stream().filter(device -> "SWITCH".equals(device.get("deviceType"))).count());
        summary.put("ports", visible.size());
        for (String state : List.of("CORRECT", "ERROR", "ILLEGAL_CONNECT", "ILLEGAL_DISCONNECT", "UNKNOWN", "PENDING", "DIRECT", "PASSIVE", "IDLE")) {
            summary.put(state.toLowerCase(Locale.ROOT), visible.stream().filter(port -> state.equals(port.get("state"))).count());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("devices", new ArrayList<>(devices.values()));
        result.put("totalDevices", devices.size());
        result.put("totalPorts", visible.size());
        result.put("refreshedAt", Timestamp.from(Instant.now()));
        return result;
    }

    public Map<String, Object> detail(Long portId) {
        if (portId == null) {
            throw badRequest("端口 ID 不能为空");
        }
        List<Map<String, Object>> rows = queryPorts(new OverviewFilter(null, null, null, null, null, null, null, null, false, portId), null);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "具体设备端口不存在");
        }
        Map<String, Object> port = enrichState(rows.get(0));
        Map<String, Object> result = new LinkedHashMap<>(port);
        result.put("events", events(port));
        result.put("alarms", alarms(port));
        result.put("timeline", timeline(port));
        result.put("ledCommands", ledCommands(port));
        return result;
    }

    @Transactional
    public Map<String, Object> setSwitchPurpose(Long portId, String purpose, String expectedVersion, Principal principal) {
        boolean inherit = "MODEL".equals(purpose);
        if (!StringUtils.hasText(expectedVersion) || purpose == null
            || (!inherit && !DevicePortProvisioningService.PORT_PURPOSES.contains(purpose))) {
            throw badRequest("请选择有效的端口用途并提交当前版本");
        }
        var rows = jdbcTemplate.queryForList("""
            select p.device_id, p.port_purpose, p.purpose_overridden, p.updated_at::text as version,
                   m.port_purpose as model_purpose
            from ports p join devices d on d.id=p.device_id
            left join device_model_ports m on m.id=p.model_port_id and m.model_id=d.model_id and m.visual_role='PORT'
            where p.id=? and d.device_type='SWITCH' and d.status='ACTIVE'
            for update of p
            """, portId);
        if (rows.isEmpty()) throw badRequest("请选择启用的交换机实例端口");
        var row = rows.get(0);
        if (!expectedVersion.equals(row.get("version"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "端口资料已更新，请刷新后重试");
        }
        String effective = inherit ? (String) row.get("model_purpose") : purpose;
        if (effective == null) throw badRequest("该端口未关联有效的型号端口，无法恢复默认用途");
        if (!"BUSINESS".equals(effective) && Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select 1 from planned_port_links
                where status='ACTIVE' and (port_a_id=? or port_b_id=?))
            """, Boolean.class, portId, portId))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该端口有活动规划链路，请先调整链路再改为非业务用途");
        }
        jdbcTemplate.update("""
            update ports set port_purpose=?, purpose_overridden=?, updated_at=clock_timestamp() where id=?
            """, effective, !inherit, portId);
        operationAuditService.log(principal.getName(), "SWITCH_PORT_PURPOSE", "PORT", portId,
            Map.of("deviceId", row.get("device_id"), "previous", row.get("port_purpose"),
                "previousOverride", row.get("purpose_overridden"), "requested", purpose, "effective", effective),
            "SUCCESS", "交换机端口用途已更新");
        return detail(portId);
    }

    public Map<String, Object> setLed(Long portId, String requestedMode, Principal principal) {
        String ledMode = normalizeUpper(requestedMode);
        if (!LED_MODES.contains(ledMode)) {
            throw badRequest("LED 模式必须是 OFF、BLINK_RED、BLINK_GREEN 或 BLINK_BLUE");
        }
        Map<String, Object> target;
        try {
            target = jdbcTemplate.queryForMap("""
                select port.id as "portId", port.port_id as "businessPortId", device.device_id as "deviceId",
                       panel.dtu_id as "dtuId", panel.panel_id as "panelId", (panel.communication='ONLINE') as "panelOnline", panel.communication as "panelCommunication",
                       controller.online_status as "dtuOnlineStatus"
                from ports port
                join devices device on device.id = port.device_id and device.device_type = 'ELECTRONIC_PATCH_PANEL'
                join panel_runtime panel on panel.device_id = device.id and panel.active = true
                join dtu_controllers controller on controller.id = panel.dtu_id and controller.archived = false
                where port.id = ?
                order by panel.updated_at desc
                limit 1
                """, portId);
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "端口不是已注册 DTU 下的真实配线架端口", error);
        }
        if (!Boolean.TRUE.equals(target.get("panelOnline")) || !"ONLINE".equals(target.get("dtuOnlineStatus"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "DTU 或配线架当前离线，不能下发 LED 定位指令");
        }
        String operator = principal == null ? "system" : principal.getName();
        ObjectNode params = objectMapper.createObjectNode();
        params.put("port_id", ((Number) target.get("businessPortId")).intValue());
        params.put("led_mode", ledMode);
        Map<String, Object> auditPayload = Map.of(
            "deviceId", target.get("deviceId"),
            "panelId", target.get("panelId"),
            "portId", target.get("businessPortId"),
            "ledMode", ledMode
        );
        try {
            Map<String, Object> result = commandDispatchService.dispatchDtuCommand(
                number(target.get("dtuId")), "SET_PORT_LED", String.valueOf(target.get("panelId")), params, operator
            );
            safeAudit(operator, portId, auditPayload, "SUCCESS", "LED 指令已发布，等待 3.8 response");
            return result;
        } catch (RuntimeException error) {
            safeAudit(operator, portId, auditPayload, "FAILED", error.getMessage());
            throw error;
        }
    }

    public Map<String, Object> commandStatus(Long commandId) {
        return controlInterfaceTestService.commandStatus(commandId);
    }

    private List<Map<String, Object>> timeline(Map<String, Object> port) {
        Object dtuId = port.get("dtuId");
        Object panelId = port.get("panelId");
        Object businessPortId = port.get("businessPortId");
        if (!(dtuId instanceof Number) || panelId == null || !(businessPortId instanceof Number)) return List.of();
        return jdbcTemplate.queryForList(
            """
            select fact_type as "source", coalesce(event_type, alarm_type, 'STATUS') as "eventType",
                   severity, expected_jumper_uid as "expectedJumperUid", actual_jumper_uid as "actualJumperUid",
                   previous_jumper_uid as "previousJumperUid", to_timestamp(payload_timestamp / 1000.0) as "eventAt"
            from nms_patch_panel_event_facts
            where dtu_id = ? and panel_id = ? and port_no = ?
            order by payload_timestamp desc nulls last, id desc
            limit 100
            """,
            ((Number) dtuId).longValue(), String.valueOf(panelId), ((Number) businessPortId).intValue()
        );
    }

    private List<Map<String, Object>> queryPorts(OverviewFilter filter, Long deviceId) {
        StringBuilder sql = new StringBuilder("""
            select port.id as "id", port.port_id as "businessPortId", port.port_name as "portName",
                   port.port_type as "portType", port.port_purpose as "portPurpose", port.speed, port.status as "assetPortStatus",
                   port.purpose_overridden as "purposeOverridden", port.updated_at::text as "purposeVersion",
                   template.port_purpose as "modelPortPurpose",
                   template.id as "modelPortId", template.row_no as "rowNo", template.col_no as "colNo",
                   template.port_order as "portOrder", template.x_percent as "xPercent", template.y_percent as "yPercent",
                   template.indicator_x_percent as "indicatorXPercent", template.indicator_y_percent as "indicatorYPercent",
                   device.id as "deviceDbId", device.device_id as "deviceId", device.device_type as "deviceType",
                   device.model_id as "modelId", device.start_u as "startU", device.u_height as "uHeight",
                   model.model_code as "modelCode", brand.name as "brandName",
                   rack.id as "rackId", rack.code as "rackCode", rack.name as "rackName",
                   room.id as "roomId", room.code as "roomCode", room.name as "roomName",
                   floor.id as "floorId", floor.name as "floorName", floor.floor_no as "floorNo",
                   building.id as "buildingId", building.code as "buildingCode", building.name as "buildingName",
                   panel.dtu_id as "dtuId", controller.code as "dtuCode", controller.customer_id as "customerId",
                   controller.online_status as "dtuOnlineStatus", panel.panel_id as "panelId",
                   panel.address as "panelAddress", registered.position as "panelPosition", (panel.communication='ONLINE') as "panelOnline", panel.communication as "panelCommunication",
                   panel.last_seen_at as "panelLastSeenAt", nms_panel.id as "nmsPanelId",
                   nms_port.id as "nmsPanelPortId", coalesce(observed.raw_dtu_status, nms_port.raw_dtu_status, 'UNKNOWN') as "mqttStatus",
                   observed.jumper_uid as "jumperUid", observed.physical_payload_timestamp as "physicalSample",
                   (registered.online and registered.offline_since is null and controller.online_status='ONLINE'
                    and (registered.last_success_at is null or
                         to_timestamp(observed.physical_payload_timestamp/1000.0)>=registered.last_success_at)
                    and (controller.last_outage_at is null or
                         to_timestamp(observed.physical_payload_timestamp/1000.0)>controller.last_outage_at)) as "sampleOnline",
                   nms_port.expected_jumper_uid as "expectedJumperUid", nms_port.active_alarm_type as "activeAlarmType",
                   coalesce(nms_port.alarm_active, false) as "alarmActive",
                   coalesce(observed.physical_status, nms_port.physical_status, 'UNKNOWN') as "physicalStatus",
                   coalesce(observed.compliance_status, nms_port.compliance_status, 'UNKNOWN') as "complianceStatus",
                   nms_port.mapping_sync_status as "mappingSyncStatus",
                   nms_port.mapping_version as "mappingVersion",
                   nms_port.pending_expected_jumper_uid as "pendingExpectedJumperUid",
                   nms_port.pending_mapping_version as "pendingMappingVersion",
                   nms_port.applied_expected_jumper_uid as "appliedExpectedJumperUid",
                   nms_port.applied_mapping_version as "appliedMappingVersion",
                   nms_port.mapping_last_published_at as "mappingLastPublishedAt",
                   nms_port.mapping_applied_at as "mappingAppliedAt",
                   nms_port.mapping_last_error_code as "mappingLastErrorCode",
                   nms_port.mapping_last_error_message as "mappingLastErrorMessage",
                   greatest(observed.last_seen_at, nms_port.last_seen_at, panel.last_seen_at) as "mqttLastSeenAt",
                   nms_switch.id as "nmsSwitchId", nms_switch.switch_code as "nmsSwitchCode",
                   nms_switch.online_status as "snmpOnlineStatus", nms_switch.last_poll_time as "switchLastPollTime",
                   switch_port.id as "nmsSwitchPortId", switch_port.if_index as "ifIndex",
                   switch_port.if_name as "ifName", switch_port.if_descr as "ifDescr",
                   switch_port.port_no as "snmpPortNo", switch_port.admin_status as "adminStatus",
                   switch_port.oper_status as "operStatus", switch_port.speed_mbps as "speedMbps",
                   switch_port.last_poll_time as "portLastPollTime", switch_port.binding_method as "snmpBindingMethod",
                   planned.passive as "passiveEndpoint", planned.wiring_confirmed_at as "wiringConfirmedAt", planned.id as "plannedLinkId", planned.source as "plannedSource",
                   planned.link_label as "plannedLinkLabel", planned.peer_port_id as "plannedPeerPortId",
                   route.device_id as "routeDeviceCode", route.start_u as "routeStartU",
                   planned.info_point_id as "infoPointDbId", info.code as "infoPointCode", info.name as "infoPointName",
                   planned_peer.port_id as "plannedPeerBusinessPortId", planned_peer.port_name as "plannedPeerPortName",
                   planned_device.rack_id as "peerRackId",peer_rack.name as "peerRackName",
                   coalesce(device.rack_id<>planned_device.rack_id,false) as "crossRack",
                   loc.link_domain as "linkDomain",loc.controlling_dtu_id as "controllingDtuId",
                   planned_device.device_id as "plannedPeerDeviceId", planned_device.device_type as "plannedPeerDeviceType",
                   verification.state as "verificationState", verification.reason_code as "verificationReasonCode",
                   verification.verification_level as "verificationLevel", verification.verified_at as "verifiedAt"
            from devices device
            left join ports port on device.id = port.device_id
            left join device_models model on model.id = device.model_id
            left join device_brands brand on brand.id = model.brand_id
            left join device_model_ports template on template.id = port.model_port_id
            left join racks rack on rack.id = device.rack_id
            left join rooms room on room.id = rack.room_id
            left join floors floor on floor.id = room.floor_id
            left join buildings building on building.id = floor.building_id
            left join panel_asset_ownership panel on panel.device_id = device.id
            left join dtu_panels registered on registered.id = panel.id
            left join dtu_controllers controller on controller.id = panel.dtu_id and controller.archived = false
            left join dtu_port_states observed
              on observed.dtu_id = panel.dtu_id and observed.panel_id = panel.panel_id and observed.port_id = port.port_id
            left join nms_patch_panels nms_panel on nms_panel.device_id = device.id
            left join nms_patch_panel_ports nms_port
              on nms_port.dtu_id = panel.dtu_id and nms_port.panel_id = panel.panel_id and nms_port.port_no = port.port_id
            left join nms_switches nms_switch
              on device.device_type = 'SWITCH' and nms_switch.device_id = device.id
            left join nms_switch_ports switch_port
              on switch_port.switch_id = nms_switch.id and switch_port.device_port_id = port.id
            left join lateral (
                select link.id, link.source, link.link_label, link.info_point_id, link.route_device_id, link.wiring_confirmed_at,
                       is_passive_panel(link.port_b_id) as passive,
                       case when link.port_a_id = port.id then link.port_b_id else link.port_a_id end as peer_port_id
                from planned_port_links link
                where link.status = 'ACTIVE' and port.id in (link.port_a_id, link.port_b_id)
                order by link.id limit 1
            ) planned on true
            left join info_points info on info.id = planned.info_point_id
            left join devices route on route.id=planned.route_device_id
            left join ports planned_peer on planned_peer.id = planned.peer_port_id
            left join devices planned_device on planned_device.id = planned_peer.device_id
            left join racks peer_rack on peer_rack.id=planned_device.rack_id
            left join rack_link_locations loc on loc.id=planned.id
            left join planned_link_verifications verification on verification.planned_link_id = planned.id
            where device.status = 'ACTIVE' and device.device_type <> 'DTU'
            """);
        List<Object> args = new ArrayList<>();
        appendEquals(sql, args, "building.id", filter.buildingId());
        appendEquals(sql, args, "floor.id", filter.floorId());
        appendEquals(sql, args, "room.id", filter.roomId());
        appendEquals(sql, args, "rack.id", filter.rackId());
        appendEquals(sql, args, "model.id", filter.modelId());
        appendEquals(sql, args, "port.id", filter.portId());
        appendEquals(sql, args, "device.id", deviceId);
        if (StringUtils.hasText(filter.deviceType())) {
            sql.append(" and device.device_type = ?");
            args.add(normalizeUpper(filter.deviceType()));
        }
        sql.append(" order by building.name nulls last, floor.floor_no nulls last, room.code nulls last, rack.display_order, device.start_u nulls last, device.id, coalesce(template.row_no, 1), coalesce(template.port_order, port.port_id), port.id");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    private Map<String, Object> enrichState(Map<String, Object> source) {
        Map<String, Object> port = new LinkedHashMap<>(source);
        String deviceType = string(port.get("deviceType"));
        Long plannedPeer = number(port.get("plannedPeerPortId"));
        String rawStatus = "ELECTRONIC_PATCH_PANEL".equals(deviceType)
            ? normalizeUpper(string(port.get("mqttStatus")))
            : normalizeUpper(string(port.get("operStatus")));
        boolean illegal = Boolean.TRUE.equals(port.get("alarmActive")) || "ILLEGAL".equals(rawStatus);
        String verificationState = normalizeUpper(string(port.get("verificationState")));
        boolean direct = plannedPeer == null && port.get("plannedLinkId") != null;
        boolean passive = Boolean.TRUE.equals(port.remove("passiveEndpoint"));
        String state = passive && plannedPeer != null ? "PASSIVE" : direct ? "DIRECT" : aggregateState(plannedPeer, verificationState, deviceType, rawStatus, illegal);
        if ("ELECTRONIC_PATCH_PANEL".equals(deviceType)) {
            state = com.smartpatch.panel.rack.PortLinkStatusService.display(plannedPeer != null,
                Boolean.TRUE.equals(port.get("sampleOnline")), number(port.get("physicalSample")), panelAge,
                string(port.get("physicalStatus")), string(port.get("jumperUid")), string(port.get("expectedJumperUid"))).name();
        }
        port.put("state", state);
        port.put("rawStatus", rawStatus == null || rawStatus.isBlank() ? "UNKNOWN" : rawStatus);
        port.put("plannedStatus", !direct && plannedPeer == null ? "NONE" : "PLANNED");
        port.put("verificationStatus", passive || plannedPeer == null ? "NOT_APPLICABLE" : verificationState == null ? "PENDING" : verificationState);
        port.put("telemetryKnown", telemetryKnown(port, deviceType, rawStatus));
        port.put("ledAvailable", "ELECTRONIC_PATCH_PANEL".equals(deviceType)
            && Boolean.TRUE.equals(port.get("panelOnline"))
            && "ONLINE".equals(port.get("dtuOnlineStatus")));
        return port;
    }

    static String aggregateState(Long plannedPeer, String verificationState, String deviceType, String rawStatus, boolean illegal) {
        if (plannedPeer != null) {
            return StringUtils.hasText(verificationState) ? verificationState : "PENDING";
        }
        if (illegal || ("ELECTRONIC_PATCH_PANEL".equals(deviceType) && "CONNECTED".equals(rawStatus))) {
            return "ERROR";
        }
        if ("SWITCH".equals(deviceType) && "UP".equals(rawStatus)) {
            return "UNKNOWN";
        }
        return "IDLE";
    }

    private boolean telemetryKnown(Map<String, Object> port, String deviceType, String rawStatus) {
        if ("ELECTRONIC_PATCH_PANEL".equals(deviceType)) {
            return Boolean.TRUE.equals(port.get("panelOnline"))
                && "ONLINE".equals(port.get("dtuOnlineStatus"))
                && !"UNKNOWN".equals(port.get("state"));
        }
        if (!"ONLINE".equals(port.get("snmpOnlineStatus"))
            || port.get("nmsSwitchPortId") == null
            || !Set.of("UP", "DOWN").contains(rawStatus)) {
            return false;
        }
        Object timestamp = port.get("portLastPollTime") != null ? port.get("portLastPollTime") : port.get("switchLastPollTime");
        return !isStale(timestamp);
    }

    private boolean isStale(Object timestamp) {
        if (timestamp == null) {
            return true;
        }
        Instant instant;
        if (timestamp instanceof Timestamp value) {
            instant = value.toInstant();
        } else if (timestamp instanceof java.time.LocalDateTime value) {
            instant = value.atZone(java.time.ZoneId.systemDefault()).toInstant();
        } else {
            return true;
        }
        return instant.isBefore(Instant.now().minus(snmpStaleAfter));
    }

    private Map<String, Object> deviceView(Map<String, Object> port) {
        Map<String, Object> device = new LinkedHashMap<>();
        for (String key : List.of(
            "deviceDbId", "deviceId", "deviceType", "modelId", "modelCode", "brandName", "startU", "uHeight",
            "rackId", "rackCode", "rackName", "roomId", "roomCode", "roomName", "floorId", "floorName", "floorNo",
            "buildingId", "buildingCode", "buildingName", "dtuId", "dtuCode", "customerId", "dtuOnlineStatus",
            "panelId", "panelAddress", "panelPosition", "panelOnline", "panelCommunication", "panelLastSeenAt", "nmsSwitchId", "nmsSwitchCode",
            "snmpOnlineStatus", "switchLastPollTime"
        )) {
            device.put(key, port.get(key));
        }
        device.put("ports", new ArrayList<Map<String, Object>>());
        return device;
    }

    private void finishDeviceView(Map<String, Object> device) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ports = (List<Map<String, Object>>) device.get("ports");
        int maxColumn = ports.stream().map(port -> number(port.get("colNo"))).filter(value -> value != null)
            .mapToInt(Long::intValue).max().orElse(Math.min(24, Math.max(1, (ports.size() + 1) / 2)));
        device.put("columnCount", Math.max(1, maxColumn));
        device.put("portCount", ports.size());
        device.put("errorCount", ports.stream().filter(port -> Set.of("ERROR", "ILLEGAL_CONNECT", "ILLEGAL_DISCONNECT").contains(port.get("state"))).count());
        device.put("unknownCount", ports.stream().filter(port -> "UNKNOWN".equals(port.get("state"))).count());
    }

    private List<Map<String, Object>> events(Map<String, Object> port) {
        if (!"ELECTRONIC_PATCH_PANEL".equals(port.get("deviceType")) || port.get("panelId") == null) {
            return List.of();
        }
        return jdbcTemplate.queryForList("""
            select id, msg_id as "msgId", payload #>> '{payload,event_id}' as "eventId",
                   payload #>> '{payload,event_type}' as "eventType",
                   payload #>> '{payload,jumper_uid}' as "jumperUid",
                   payload #>> '{payload,previous_jumper_uid}' as "previousJumperUid",
                   received_at as "receivedAt"
            from mqtt_messages
            where direction = 'UPLINK'
              and payload #>> '{payload,panel_id}' = ?
              and payload #>> '{payload,port_id}' = ?
              and payload #>> '{payload,event_type}' in ('CONNECT', 'DISCONNECT', 'MOVE')
            order by received_at desc, id desc
            limit 100
            """, String.valueOf(port.get("panelId")), String.valueOf(port.get("businessPortId")));
    }

    private List<Map<String, Object>> alarms(Map<String, Object> port) {
        List<Object> args = new ArrayList<>();
        args.add(port.get("id"));
        args.add(port.get("nmsPanelPortId"));
        return jdbcTemplate.queryForList("""
            select id, alert_no as "alertNo", alert_type as "alertType", severity, title, content,
                   status, lifecycle_status as "lifecycleStatus", first_seen_at as "firstSeenAt",
                   last_seen_at as "lastSeenAt", occurrence_count as "occurrenceCount"
            from alerts
            where (source_type = 'PORT' and source_id = ?)
               or (source_type in ('PATCH_PANEL_PORT', 'PANEL_PORT') and source_id = ?)
            order by last_seen_at desc, id desc
            limit 100
            """, args.toArray());
    }

    private List<Map<String, Object>> ledCommands(Map<String, Object> port) {
        if (!"ELECTRONIC_PATCH_PANEL".equals(port.get("deviceType")) || port.get("dtuId") == null || port.get("panelId") == null) {
            return List.of();
        }
        return jdbcTemplate.queryForList("""
            select id as "commandId", command_no as "commandNo", status, issued_by as "issuedBy",
                   error_code as "errorCode", error_message as "errorMessage", result_message as "resultMessage",
                   published_at as "publishedAt", responded_at as "respondedAt", finished_at as "finishedAt", created_at as "createdAt"
            from commands
            where command_type = 'SET_PORT_LED' and target_id = ?
              and payload::jsonb #>> '{target}' = ?
              and payload::jsonb #>> '{params,port_id}' = ?
            order by created_at desc, id desc
            limit 20
            """, port.get("dtuId"), String.valueOf(port.get("panelId")), String.valueOf(port.get("businessPortId")));
    }

    private boolean matchesKeyword(Map<String, Object> port, String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return true;
        }
        String haystack = String.join(" ",
            string(port.get("deviceId")), string(port.get("businessPortId")), string(port.get("portName")),
            string(port.get("infoPointCode")), string(port.get("infoPointName")),
            string(port.get("plannedPeerDeviceId")), string(port.get("plannedPeerPortName"))
        ).toLowerCase(Locale.ROOT);
        return haystack.contains(keyword);
    }

    private void appendEquals(StringBuilder sql, List<Object> args, String expression, Long value) {
        if (value != null) {
            sql.append(" and ").append(expression).append(" = ?");
            args.add(value);
        }
    }

    private void safeAudit(String operator, Long portId, Object payload, String status, String message) {
        try {
            operationAuditService.log(operator, "PORT_LED_CONTROL", "PORT", portId, payload, status, message);
        } catch (RuntimeException auditError) {
            log.error("Failed to write port LED audit: portId={}, status={}", portId, status, auditError);
        }
    }

    private String normalizeKeyword(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : null;
    }

    private String normalizeUpper(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : null;
    }

    private String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record OverviewFilter(
        Long buildingId,
        Long floorId,
        Long roomId,
        Long rackId,
        String deviceType,
        Long modelId,
        String state,
        String keyword,
        Boolean abnormalOnly,
        Long portId
    ) {
        public OverviewFilter() {
            this(null, null, null, null, null, null, null, null, false, null);
        }
    }
}
