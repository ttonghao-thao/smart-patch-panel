package com.smartpatch.panel.rack;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PortTopologyService {

    private final JdbcTemplate jdbcTemplate;
    private final RackEventPublisher eventPublisher;
    private final NmsOperationAuditService auditService;
    private final PlannedLinkVerificationService verificationService;

    @Value("${app.port-overview.snmp-stale-after:5m}")
    private Duration snmpStaleAfter = Duration.ofMinutes(5);

    @org.springframework.beans.factory.annotation.Value("${app.link-verification.panel-stale-after:5m}")
    private java.time.Duration panelAge = java.time.Duration.ofMinutes(5);

    public List<Map<String, Object>> plannedLinks(Long rackId) {
        var links = jdbcTemplate.queryForList(
            """
                select link.*, route.device_id as route_device_code, route.start_u as route_start_u,
                       switch_device.rack_id as "switchRackId",panel_device.rack_id as "panelRackId",
                       coalesce(switch_device.rack_id<>panel_device.rack_id,false) as "crossRack",
                       sr.rack_name as "switchRackName",pr.rack_name as "panelRackName",
                       sr.default_dtu_id as "defaultManagementDomainId",sr.domain_label as "switchDomain",
                       owner.dtu_id as "controllingDtuId",
                       switch_device.device_id as switch_device_id,
                       switch_device.start_u as switch_start_u,
                       switch_device.u_height as switch_u_height,
                       switch_port.port_id as switch_port_id,
                       switch_port.port_name as switch_port_name,
                       panel_device.device_id as panel_device_id, panel_device.device_type as panel_type,
                       panel_device.start_u as panel_start_u,
                       panel_device.u_height as panel_u_height,
                       panel_port.port_id as panel_port_id,
                       panel_port.port_name as panel_port_name,
                       dtu.id as dtu_id,
                       dtu.code as dtu_code,
                       dtu_panels.panel_id as dtu_panel_id,
                       panel_state.jumper_uid as mapping_actual_jumper_uid,
                       nms_port.expected_jumper_uid as mapping_expected_jumper_uid,
                       nms_port.pending_expected_jumper_uid as mapping_pending_jumper_uid,
                       nms_port.applied_expected_jumper_uid as mapping_applied_jumper_uid,
                       nms_port.mapping_sync_status,
                       nms_port.mapping_version,
                       nms_port.pending_mapping_version,
                       nms_port.applied_mapping_version,
                       nms_port.mapping_last_published_at,
                       nms_port.mapping_applied_at,
                       nms_port.mapping_last_error_code,
                       nms_port.mapping_last_error_message,
                       info_point.code as info_point_code,
                       building.name as info_point_building_name,
                       floor.name as info_point_floor_name,
                       room.name as info_point_room_name,
                       case when link.port_b_id is null then 'DIRECT' when is_passive_panel_type(panel_device.device_type) then 'PASSIVE' else coalesce(verification.state, 'PENDING') end as verification_state,
                       case when link.port_b_id is null or is_passive_panel_type(panel_device.device_type) then 'NOT_APPLICABLE' else coalesce(verification.reason_code, 'AWAITING_EVIDENCE') end as verification_reason_code,
                       coalesce(verification.verification_level, 'NONE') as verification_level,
                       verification.panel_status,
                       verification.panel_jumper_uid,
                       verification.panel_observed_at,
                       panel_state.raw_dtu_status, nms_port.active_alarm_type, nms_port.alarm_active,
                       sw_port.admin_status as switch_admin_status, sw_port.oper_status as switch_oper_status,
                       sw_port.last_poll_time as switch_observed_at,
                       case when sw_port.id is null then 'UNBOUND'
                            when sw.online_status <> 'ONLINE' then 'OFFLINE'
                            when sw_port.last_poll_time is null or sw_port.last_poll_time < now() - (? * interval '1 millisecond') then 'STALE'
                            else 'OBSERVED' end as switch_diagnostic_status,
                       changes.previous_admin_status, changes.previous_oper_status,
                       changes.admin_status as changed_admin_status, changes.oper_status as changed_oper_status,
                       changes.changed_at as switch_changed_at,
                       verification.verified_at
                from planned_port_links link
                left join devices route on route.id=link.route_device_id
                join ports switch_port on switch_port.id = link.port_a_id
                left join ports panel_port on panel_port.id = link.port_b_id
                join devices switch_device on switch_device.id = switch_port.device_id
                left join devices panel_device on panel_device.id = panel_port.device_id
                left join rack_domains sr on sr.rack_id=switch_device.rack_id
                left join rack_location pr on pr.rack_id=panel_device.rack_id
                left join nms_switches sw on sw.device_id = switch_device.id
                left join nms_switch_ports sw_port on sw_port.switch_id = sw.id and sw_port.device_port_id = switch_port.id
                left join switch_port_state_changes changes on changes.device_port_id = sw_port.device_port_id
                left join panel_asset_ownership owner on owner.device_id=panel_port.device_id
                left join lateral (
                    select p.* from dtu_panels p where p.device_id=panel_port.device_id and p.active
                      and not exists(select from dtu_panels other where other.device_id=p.device_id and other.active and other.id<>p.id)
                ) dtu_panels on true
                left join dtu_controllers dtu on dtu.id = dtu_panels.dtu_id and dtu.archived = false
                left join dtu_port_states panel_state
                  on panel_state.dtu_id = dtu_panels.dtu_id
                 and panel_state.panel_id = dtu_panels.panel_id
                 and panel_state.port_id = panel_port.port_id
                left join nms_patch_panel_ports nms_port
                  on nms_port.dtu_id = dtu_panels.dtu_id
                 and nms_port.panel_id = dtu_panels.panel_id
                 and nms_port.port_no = panel_port.port_id
                left join info_points info_point on info_point.id = link.info_point_id
                left join floors floor on floor.id = info_point.floor_id
                left join buildings building on building.id = floor.building_id
                left join rooms room on room.id = info_point.room_id
                left join planned_link_verifications verification on verification.planned_link_id = link.id
                    and panel_device.device_type = 'ELECTRONIC_PATCH_PANEL'
                where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE'
                order by link.id
                """,
            snmpStaleAfter.toMillis(), rackId
        );
        PortLinkStatusService.attachRfid(jdbcTemplate, links, panelAge);
        return links;
    }

    @Transactional
    public Map<String, Object> createPlannedLink(Long rackId, Long portAId, Long portBId, Long infoPointId, String label) {
        return createPlannedLink(rackId, portAId, portBId, infoPointId, label, null);
    }

    @Transactional
    public Map<String, Object> createPlannedLink(Long rackId, Long portAId, Long portBId, Long infoPointId,
        String label, Long routeDeviceId) {
        if (portBId == null && infoPointId == null) throw badRequest("直连必须绑定信息点");
        Map<String, Object> link = createPlannedLinkRecord(
            rackId,
            portAId,
            portBId,
            infoPointId,
            "MANUAL",
            null,
            label, routeDeviceId
        );
        return plannedLink(rackId, ((Number) link.get("id")).longValue());
    }

    @Transactional
    public Map<String, Object> createStaticPlannedLink(
        Long rackId,
        Long portAId,
        Long portBId,
        Long infoPointId,
        Long staticLinkId,
        String label
    ) {
        if (staticLinkId == null) {
            throw badRequest("静态链路记录不能为空");
        }
        if (infoPointId == null) {
            throw badRequest("静态链路必须绑定信息点");
        }
        return createPlannedLinkRecord(rackId, portAId, portBId, infoPointId, "STATIC", staticLinkId, label, null);
    }

    public EndpointPair validatePlannedLink(Long rackId, Long portAId, Long portBId, Long infoPointId) {
        return validatePlannedLink(rackId, portAId, portBId, infoPointId, null);
    }

    private EndpointPair validatePlannedLink(
        Long rackId,
        Long portAId,
        Long portBId,
        Long infoPointId,
        Long excludedLinkId
    ) {
        validateEndpointPair(portAId, portBId, Set.of());
        validateRackPorts(rackId, portAId, portBId);
        EndpointPair endpoints = normalizeSwitchPatchEndpoints(portAId, portBId);
        if (infoPointId != null) {
            validateInfoPoint(rackId, portBId == null ? portAId : endpoints.panelPortId(), infoPointId, excludedLinkId);
        }
        Set<Long> occupied = new HashSet<>(jdbcTemplate.queryForList(
            """
                select port_id
                from (
                    select port_a_id as port_id from planned_port_links
                    where status = 'ACTIVE' and (?::bigint is null or id <> ?)
                    union all
                    select port_b_id as port_id from planned_port_links
                    where status = 'ACTIVE' and (?::bigint is null or id <> ?)
                ) occupied_ports
                """,
            Long.class,
            excludedLinkId,
            excludedLinkId,
            excludedLinkId,
            excludedLinkId
        ));
        validateEndpointPair(endpoints.switchPortId(), endpoints.panelPortId(), occupied);
        return endpoints;
    }

    private Map<String, Object> createPlannedLinkRecord(
        Long rackId,
        Long portAId,
        Long portBId,
        Long infoPointId,
        String source,
        Long staticLinkId,
        String label, Long routeDeviceId
    ) {
        EndpointPair endpoints = validatePlannedLink(rackId, portAId, portBId, infoPointId);
        validateRoute(endpoints.switchRackId(), portBId, routeDeviceId);
        Map<String, Object> link = jdbcTemplate.queryForMap(
            """
                insert into planned_port_links(
                    rack_id, port_a_id, port_b_id, info_point_id, source, static_link_id, link_label, route_device_id
                )
                values (?, ?, ?, ?, ?, ?, ?, ?)
                returning *,port_rack(port_b_id) as panel_rack_id
                """,
            endpoints.switchRackId(),
            endpoints.switchPortId(),
            endpoints.panelPortId(),
            infoPointId,
            source,
            staticLinkId,
            label, routeDeviceId
        );
        if (portBId != null && !endpoints.passive()) verificationService.request(((Number) link.get("id")).longValue(), "PLAN_CREATED");
        publishChange(Map.of(),link);
        return link;
    }

    public List<Map<String, Object>> availableInfoPoints(
        Long rackId,
        Long panelPortId,
        Long floorId,
        Long roomId,
        Long excludedLinkId,
        String keyword
    ) {
        Long buildingId = endpointBuildingId(rackId, panelPortId);
        List<Object> args = new ArrayList<>();
        args.add(buildingId);
        args.add(excludedLinkId);
        args.add(excludedLinkId);
        String floorFilter = "";
        if (floorId != null) {
            floorFilter = " and floor.id = ?";
            args.add(floorId);
        }
        String roomFilter = "";
        if (roomId != null) {
            roomFilter = " and info_point.room_id = ?";
            args.add(roomId);
        }
        String keywordFilter = "";
        if (StringUtils.hasText(keyword)) {
            keywordFilter = """
                 and (
                   info_point.code ilike ?
                   or coalesce(profile.ip_address, '') ilike ?
                   or coalesce(profile.mac_address, '') ilike ?
                   or coalesce(info_point.name, '') ilike ?
                   or coalesce(profile.department, '') ilike ?
                 )
                """;
            String search = "%" + keyword.trim() + "%";
            args.add(search);
            args.add(search);
            args.add(search);
            args.add(search);
            args.add(search);
        }
        return jdbcTemplate.queryForList(
            """
                select info_point.id,
                       info_point.code as "infoPointId",
                       info_point.name as "hostName",
                       info_point.point_type as "pointType",
                       info_point.service_type as "serviceType",
                       profile.ip_address as "ipAddress",
                       profile.mac_address as "macAddress",
                       profile.department,
                       profile.person_name as "contactName",
                       profile.phone,
                       building.name as "buildingName",
                       floor.name as "floorName",
                       room.name as "roomName",
                       room.room_type as "roomType"
                from info_points info_point
                join floors floor on floor.id = info_point.floor_id
                join buildings building on building.id = floor.building_id
                join rooms room on room.id = info_point.room_id
                left join info_point_profiles profile on profile.info_point_id = info_point.id
                where building.id = ?
                  and info_point.status = 'ACTIVE'
                  and not exists (
                    select 1 from planned_port_links occupied
                    where occupied.info_point_id = info_point.id and occupied.status = 'ACTIVE'
                      and (?::bigint is null or occupied.id <> ?)
                  )
                """ + floorFilter + roomFilter + keywordFilter + " order by floor.floor_no, room.name, info_point.code",
            args.toArray()
        );
    }

    private void validateRoute(Long rackId, Long portBId, Long routeDeviceId) {
        if (routeDeviceId == null) return;
        if (portBId != null) throw badRequest("只有直连信息点可登记无端口途经设备");
        if (jdbcTemplate.queryForList("""
            select d.id from devices d join rack_route_devices r on r.id=d.id
            where d.id=? and r.rack_id=? for share of d
            """, Long.class, routeDeviceId, rackId).isEmpty()) {
            throw badRequest("请选择交换机所在机柜已上架的无端口设备");
        }
    }

    public Map<String, Object> precheckManualLink(Long rackId, Long portAId, Long portBId, Long routeDeviceId) {
        EndpointPair endpoints = validatePlannedLink(rackId, portAId, portBId, null);
        validateRoute(endpoints.switchRackId(), portBId, routeDeviceId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("switchPortId", endpoints.switchPortId());
        result.put("panelPortId", endpoints.panelPortId());
        result.put("available", true);
        return result;
    }

    @Transactional
    public Map<String, Object> updateManualInfoPoint(
        Long rackId,
        Long linkId,
        Long infoPointId,
        String operator,
        String traceId
    ) {
        return updateManualInfoPoint(rackId, linkId, infoPointId, operator, traceId, null);
    }

    @Transactional
    public Map<String, Object> updateManualInfoPoint(Long rackId, Long linkId, Long infoPointId,
        String operator, String traceId, Long expectedVersion) {
        return updateManualInfoPoint(rackId, linkId, infoPointId, operator, traceId, expectedVersion, false, null);
    }

    @Transactional
    public Map<String, Object> updateManualInfoPoint(Long rackId, Long linkId, Long infoPointId,
        String operator, String traceId, Long expectedVersion, boolean changeRoute, Long routeDeviceId) {
        Map<String, Object> existing = activeLinkForUpdate(rackId, linkId);
        checkVersion(existing, expectedVersion);
        requireManual(existing);
        Long panelPortId = number(existing.get("port_b_id"));
        Long oldRoute = number(existing.get("route_device_id"));
        Long route = changeRoute ? routeDeviceId : oldRoute;
        validateRoute(number(existing.get("rack_id")), panelPortId, route);
        if (infoPointId != null) {
            validateInfoPoint(rackId, panelPortId == null ? number(existing.get("port_a_id")) : panelPortId, infoPointId, linkId);
        } else if (panelPortId == null) {
            throw badRequest("直连必须绑定信息点");
        }
        Map<String, Object> updated = jdbcTemplate.queryForMap(
            """
                update planned_port_links
                set info_point_id = ?, route_device_id = ?, wiring_confirmed_by = null, wiring_confirmed_at = null, version = version + 1, updated_at = now()
                where id = ? and ? in (rack_id,port_rack(port_b_id)) and status = 'ACTIVE' and source = 'MANUAL'
                returning *,port_rack(port_b_id) as panel_rack_id
                """,
            infoPointId, route,
            linkId,
            rackId
        );
        audit(operator, "RACK_PLANNED_LINK_INFO_POINT_UPDATE", linkId, Map.of(
            "traceId", safe(traceId),
            "oldRouteDeviceId", nullable(oldRoute),
            "newRouteDeviceId", nullable(route),
            "oldInfoPointId", nullable(existing.get("info_point_id")),
            "newInfoPointId", nullable(infoPointId)
        ), "手动规划信息点已更新");
        publishChange(existing,updated);
        return plannedLink(rackId, linkId);
    }

    @Transactional
    public Map<String, Object> moveManualEndpoint(
        Long rackId,
        Long linkId,
        String movingEnd,
        Long targetPortId,
        Long expectedVersion,
        String operator,
        String traceId
    ) {
        Map<String, Object> existing = activeLinkForUpdate(rackId, linkId);
        requireManual(existing);
        Long currentVersion = number(existing.get("version"));
        if (expectedVersion == null || !expectedVersion.equals(currentVersion)) {
            throw conflict("规划链路已被其他操作修改，请刷新后重试");
        }
        String normalizedEnd = normalize(movingEnd);
        Long oldSwitchPortId = number(existing.get("port_a_id"));
        Long oldPanelPortId = number(existing.get("port_b_id"));
        if (targetPortId == null || (oldPanelPortId == null && !"SWITCH".equals(normalizedEnd))) {
            throw badRequest("请选择有效的链路端点");
        }
        Long candidateA;
        Long candidateB;
        if ("SWITCH".equals(normalizedEnd)) {
            candidateA = targetPortId;
            candidateB = oldPanelPortId;
        } else if ("PANEL".equals(normalizedEnd) || "PATCH_PANEL".equals(normalizedEnd)) {
            candidateA = oldSwitchPortId;
            candidateB = targetPortId;
            normalizedEnd = "PANEL";
        } else {
            throw badRequest("请选择要移动的交换机端或配线架端");
        }
        Long retainedRack = "SWITCH".equals(normalizedEnd) ? number(existing.get("panel_rack_id")) : number(existing.get("rack_id"));
        if (retainedRack == null) {
            retainedRack = jdbcTemplate.queryForObject("select port_rack(?)",Long.class,candidateA);
            if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select count(distinct customer_id)>1 from rack_customers where rack_id in (?,?)
                """, Boolean.class, existing.get("rack_id"), retainedRack))) {
                throw conflict("直连端点不能移至其他客户的机柜");
            }
        }
        EndpointPair endpoints = validatePlannedLink(
            retainedRack,
            candidateA,
            candidateB,
            number(existing.get("info_point_id")),
            linkId
        );
        validateRoute(endpoints.switchRackId(), candidateB, number(existing.get("route_device_id")));
        Map<String, Object> updated = jdbcTemplate.queryForMap(
            """
                update planned_port_links
                set rack_id = ?, port_a_id = ?, port_b_id = ?, wiring_confirmed_by = null, wiring_confirmed_at = null, version = version + 1, updated_at = now()
                where id = ? and ? in (rack_id,port_rack(port_b_id)) and status = 'ACTIVE' and source = 'MANUAL' and version = ?
                returning *,port_rack(port_b_id) as panel_rack_id
                """,
            endpoints.switchRackId(),
            endpoints.switchPortId(),
            endpoints.panelPortId(),
            linkId,
            rackId,
            expectedVersion
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("traceId", safe(traceId));
        payload.put("movingEnd", normalizedEnd);
        payload.put("oldSwitchPortId", oldSwitchPortId);
        payload.put("newSwitchPortId", endpoints.switchPortId());
        payload.put("oldPanelPortId", oldPanelPortId);
        payload.put("newPanelPortId", endpoints.panelPortId());
        payload.put("infoPointId", nullable(existing.get("info_point_id")));
        audit(operator, "RACK_PLANNED_LINK_ENDPOINT_MOVE", linkId, payload, "手动规划端点已移动");
        if (endpoints.passive()) {
            jdbcTemplate.update("delete from planned_link_verifications where planned_link_id = ?", linkId);
        } else if (candidateB != null) verificationService.request(linkId, "PLAN_ENDPOINT_MOVED");
        publishChange(existing,updated);
        return plannedLink(endpoints.switchRackId(), linkId);
    }

    @Transactional
    public void deletePlannedLink(Long rackId, Long linkId) {
        deletePlannedLink(rackId, linkId, null);
    }

    @Transactional
    public Map<String, Object> confirmWiring(Long rackId, Long linkId, Long expectedVersion, String operator) {
        var existing = activeLinkForUpdate(rackId, linkId);
        if (expectedVersion == null) throw badRequest("请提供当前规划版本");
        checkVersion(existing, expectedVersion);
        if (existing.get("info_point_id") == null || !Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select is_passive_panel(?)", Boolean.class, existing.get("port_b_id")))) {
            throw badRequest("仅已绑定信息点的普通配线架链路可人工确认");
        }
        var updated = jdbcTemplate.queryForMap("""
            update planned_port_links set wiring_confirmed_by=?, wiring_confirmed_at=now(), version=version+1
            where id=? returning *,port_rack(port_b_id) as panel_rack_id
            """, operator, linkId);
        audit(operator, "RACK_WIRING_CONFIRM", linkId, updated, "普通配线架接线已人工确认");
        publishChange(existing, updated);
        return updated;
    }

    private void checkVersion(Map<String, Object> existing, Long expectedVersion) {
        if (expectedVersion != null && !expectedVersion.equals(number(existing.get("version")))) {
            throw conflict("规划链路已被其他操作修改，请刷新后重试");
        }
    }

    @Transactional
    public void deletePlannedLink(Long rackId, Long linkId, Long expectedVersion) {
        var existing = activeLinkForUpdate(rackId,linkId);
        checkVersion(existing, expectedVersion);
        int updated = jdbcTemplate.update(
            "update planned_port_links set status = 'INACTIVE', updated_at = now() where id = ? and ? in (rack_id,port_rack(port_b_id)) and status = 'ACTIVE'",
            linkId,
            rackId
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        Object staticLinkId = existing.get("static_link_id");
        if ("STATIC".equals(String.valueOf(existing.get("source"))) && staticLinkId instanceof Number number) {
            jdbcTemplate.update(
                "update static_links set status = 'INACTIVE', updated_at = now() where id = ? and status = 'ACTIVE'",
                number.longValue()
            );
        }
        publishChange(existing, Map.of("id",linkId,"status","INACTIVE"));
    }

    public void validateEndpointPair(Long portAId, Long portBId, Set<Long> occupiedEndpoints) {
        if (portAId == null) {
            throw badRequest("请选择交换机端口");
        }
        if (portAId.equals(portBId)) {
            throw badRequest("链路两端不能是同一个端口");
        }
        if (occupiedEndpoints.contains(portAId) || (portBId != null && occupiedEndpoints.contains(portBId))) {
            throw badRequest("规划链路端口已被其他活动链路占用");
        }
    }

    public void validateLinkTypePair(String linkType, String deviceTypeA, String deviceTypeB) {
        String type = normalize(linkType);
        String a = normalize(deviceTypeA);
        String b = normalize(deviceTypeB);
        boolean hasDtu = isDtu(a) || isDtu(b);
        boolean hasSwitch = isSwitch(a) || isSwitch(b);
        boolean hasPatch = isSwitch(a) != isSwitch(b) && isPatchPanel(isSwitch(a) ? b : a);
        if ("SWITCH_PATCH".equals(type)) {
            if (!(hasSwitch && hasPatch) || hasDtu) {
                throw badRequest("交换机-配线架链路只能连接交换机端口和配线架端口");
            }
            return;
        }
        throw badRequest("链路规划只支持交换机端口连接配线架端口");
    }

    private void validateRackPorts(Long rackId, Long portAId, Long portBId) {
        Integer count = jdbcTemplate.queryForObject(
            """
                with endpoints as (
                select rack.id as rack_id,building.id as building_id
                from ports p
                join devices d on d.id = p.device_id
                join racks rack on rack.id = d.rack_id
                join rooms room on room.id = rack.room_id
                join floors floor on floor.id = room.floor_id
                join buildings building on building.id = floor.building_id
                where p.id in (?, ?) and d.start_u is not null
                  and rack.status = 'ACTIVE'
                  and d.status = 'ACTIVE'
                  and d.profile_status = 'READY'
                  and upper(coalesce(p.status, 'FREE')) not in ('INACTIVE', 'DISABLED')
                order by p.id for update of p,d
                )
                select case when bool_or(rack_id=?) and count(distinct building_id)=1
                  and (select count(distinct customer_id) from rack_customers
                       where rack_id in (select rack_id from endpoints))<=1 then count(*) else 0 end from endpoints
                """,
            Integer.class,
            portAId,
            portBId,
            rackId
        );
        if (count == null || count != (portBId == null ? 1 : 2)) {
            throw badRequest("请核对端口和设备已启用、已上架且资料完整，两端应在同一楼栋、客户一致并包含当前机柜");
        }
    }

    private EndpointPair normalizeSwitchPatchEndpoints(Long portAId, Long portBId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select p.id, d.device_id, d.rack_id, p.port_name,
                       coalesce(p.port_type, '') as port_type, p.port_purpose, pt.media,
                       coalesce(d.device_type, '') as device_type
                from ports p
                join devices d on d.id = p.device_id
                left join port_types pt on pt.code = p.port_type
                where p.id in (?, ?)
                order by p.id for update of p
                """,
            portAId,
            portBId
        );
        if (rows.size() != (portBId == null ? 1 : 2)) {
            throw badRequest("端口不存在，请刷新后重新选择");
        }
        rows.forEach(row -> {
            String endpoint = row.get("device_id") + " / " + row.get("port_name");
            if (!"RJ45".equals(row.get("port_type")) || !"COPPER".equals(row.get("media"))) {
                throw badRequest(endpoint + " 不符合 RJ45 铜缆接口要求，请核对端口类型");
            }
            if ("UNKNOWN".equals(row.get("port_purpose"))) {
                String action = "SWITCH".equals(row.get("device_type"))
                    ? "请在端口管理核实该交换机端口，确认为业务口后单独设置为“业务”"
                    : "请在设备型号管理核实该端口用途，修改型号会影响使用默认用途的设备";
                throw badRequest(endpoint + " 用途待核对。" + action);
            }
            if (!"BUSINESS".equals(row.get("port_purpose"))) {
                throw badRequest(endpoint + " 不是业务口，请选择 RJ45 铜缆业务端口");
            }
        });
        Map<String, Object> first = rows.stream()
            .filter(row -> ((Number) row.get("id")).longValue() == portAId)
            .findFirst()
            .orElseThrow(() -> badRequest("端口不存在，请刷新后重新选择"));
        if (portBId == null) {
            if (!isSwitch(normalize(String.valueOf(first.get("device_type"))))) throw badRequest("直连必须选择交换机端口");
            return new EndpointPair(portAId, null, number(first.get("rack_id")), false);
        }
        Map<String, Object> second = rows.stream()
            .filter(row -> ((Number) row.get("id")).longValue() == portBId)
            .findFirst()
            .orElseThrow(() -> badRequest("端口不存在，请刷新后重新选择"));
        String firstType = String.valueOf(first.get("device_type"));
        String secondType = String.valueOf(second.get("device_type"));
        validateLinkTypePair("SWITCH_PATCH", firstType, secondType);
        return isSwitch(normalize(firstType))
            ? new EndpointPair(portAId, portBId, number(first.get("rack_id")), !"ELECTRONIC_PATCH_PANEL".equals(secondType))
            : new EndpointPair(portBId, portAId, number(second.get("rack_id")), !"ELECTRONIC_PATCH_PANEL".equals(firstType));
    }

    private void validateInfoPoint(Long rackId, Long panelPortId, Long infoPointId, Long excludedLinkId) {
        Long buildingId = endpointBuildingId(rackId, panelPortId);
        jdbcTemplate.queryForList("select id from info_points where id=? for update", infoPointId);
        Integer count = jdbcTemplate.queryForObject(
            """
                select count(*)
                from info_points info_point
                join floors floor on floor.id = info_point.floor_id
                join buildings building on building.id = floor.building_id
                join rooms room on room.id = info_point.room_id and room.floor_id = floor.id
                where info_point.id = ?
                  and floor.building_id = ?
                  and info_point.status = 'ACTIVE'
                  and not exists (
                    select 1 from planned_port_links occupied
                    where occupied.info_point_id = info_point.id and occupied.status = 'ACTIVE'
                      and (?::bigint is null or occupied.id <> ?)
                  )
                """,
            Integer.class,
            infoPointId,
            buildingId,
            excludedLinkId,
            excludedLinkId
        );
        if (count == null || count != 1) {
            throw badRequest("信息点不存在、未启用、已被占用或不属于机柜所在楼栋");
        }
    }

    private Map<String, Object> activeLinkForUpdate(Long rackId, Long linkId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select *,port_rack(port_b_id) as panel_rack_id from planned_port_links
                where id = ? and ? in (rack_id,port_rack(port_b_id)) and status = 'ACTIVE'
                for update
                """,
            linkId,
            rackId
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        return rows.get(0);
    }

    private void requireManual(Map<String, Object> link) {
        if (!"MANUAL".equals(normalize(String.valueOf(link.get("source"))))) {
            throw badRequest("静态导入规划保持只读，请通过静态链路数据调整");
        }
    }

    private void audit(String operator, String action, Long linkId, Object payload, String message) {
        if (auditService != null) {
            auditService.log(safe(operator), action, "PLANNED_PORT_LINK", linkId, payload, "SUCCESS", message);
        }
    }

    private Object nullable(Object value) {
        return value == null ? "" : value;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private Long endpointBuildingId(Long rackId, Long panelPortId) {
        List<Long> buildingIds = jdbcTemplate.queryForList(
            """
                select floor.building_id
                from ports port
                join devices device on device.id = port.device_id
                join racks rack on rack.id = device.rack_id
                join rooms room on room.id = rack.room_id
                join floors floor on floor.id = room.floor_id
                where floor.building_id=(select building_id from rack_location where rack_id=?)
                  and port.id = ?
                  and rack.status = 'ACTIVE'
                  and device.status = 'ACTIVE'
                  and device.profile_status = 'READY'
                  and upper(coalesce(port.status, 'FREE')) not in ('INACTIVE', 'DISABLED')
                  and (
                    upper(coalesce(device.device_type, '')) like '%SWITCH%'
                    or device.device_type like '%交换机%'
                    or upper(coalesce(device.device_type, '')) like '%PATCH%'
                    or upper(coalesce(device.device_type, '')) like '%PANEL%'
                    or coalesce(device.device_type, '') like '%配线%'
                  )
                """,
            Long.class,
            rackId,
            panelPortId
        );
        if (buildingIds.size() != 1) {
            throw badRequest("所选端口不存在或不属于当前机柜");
        }
        return buildingIds.get(0);
    }

    private Map<String, Object> plannedLink(Long rackId, Long linkId) {
        return plannedLinks(rackId).stream()
            .filter(link -> ((Number) link.get("id")).longValue() == linkId)
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在"));
    }

    private boolean isDtu(String value) {
        return value.contains("DTU");
    }

    private boolean isSwitch(String value) {
        return value.contains("SWITCH") || value.contains("交换机");
    }

    private boolean isPatchPanel(String value) {
        return value.contains("PATCH") || value.contains("PANEL") || value.contains("配线");
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private void publishChange(Map<String,Object> before, Map<String,Object> after) {
        var racks = new HashSet<Long>();
        for (var row : List.of(before,after)) {
            for (var key : List.of("rack_id","panel_rack_id")) {
                if (row.get(key) instanceof Number value) racks.add(value.longValue());
            }
        }
        for (Long rack : racks) {
            eventPublisher.publishAfterCommit(rack, "LINK_CHANGED", after);
            eventPublisher.publishAfterCommit(rack, "RACK_STATUS_SNAPSHOT", Map.of("rackId", rack));
        }
    }

    public static final class PlanningValidationException extends ResponseStatusException {
        private PlanningValidationException(String message) {
            super(HttpStatus.BAD_REQUEST, message);
        }
    }

    private PlanningValidationException badRequest(String message) {
        return new PlanningValidationException(message);
    }

    private ResponseStatusException conflict(String message) {
        return new RackConflictException(message);
    }

    public record EndpointPair(Long switchPortId, Long panelPortId, Long switchRackId, boolean passive) {
    }
}
