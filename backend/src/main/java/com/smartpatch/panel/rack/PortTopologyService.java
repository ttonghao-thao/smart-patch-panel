package com.smartpatch.panel.rack;

import com.smartpatch.panel.phase2.AlertService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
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
    private final PortLinkStatusService statusService;
    private final RackEventPublisher eventPublisher;
    private final AlertService alertService;

    public List<Map<String, Object>> plannedLinks(Long rackId) {
        return jdbcTemplate.queryForList(
            """
                select link.*,
                       switch_device.device_id as switch_device_id,
                       switch_device.start_u as switch_start_u,
                       switch_device.u_height as switch_u_height,
                       switch_port.port_id as switch_port_id,
                       switch_port.port_name as switch_port_name,
                       panel_device.device_id as panel_device_id,
                       panel_device.start_u as panel_start_u,
                       panel_device.u_height as panel_u_height,
                       panel_port.port_id as panel_port_id,
                       panel_port.port_name as panel_port_name,
                       info_point.code as info_point_code,
                       building.name as info_point_building_name,
                       floor.name as info_point_floor_name,
                       room.name as info_point_room_name
                from planned_port_links link
                join ports switch_port on switch_port.id = link.port_a_id
                join ports panel_port on panel_port.id = link.port_b_id
                join devices switch_device on switch_device.id = switch_port.device_id
                join devices panel_device on panel_device.id = panel_port.device_id
                left join info_points info_point on info_point.id = link.info_point_id
                left join floors floor on floor.id = info_point.floor_id
                left join buildings building on building.id = floor.building_id
                left join rooms room on room.id = info_point.room_id
                where link.rack_id = ? and link.status = 'ACTIVE'
                order by link.id
                """,
            rackId
        );
    }

    public List<Map<String, Object>> actualLinks(Long rackId) {
        return jdbcTemplate.queryForList(
            """
                select link.*, pa.port_id as port_a_business_id, pb.port_id as port_b_business_id,
                       pa.port_name as port_a_name, pb.port_name as port_b_name,
                       da.device_id as device_a_id, db.device_id as device_b_id
                from actual_port_links link
                join ports pa on pa.id = link.port_a_id
                join ports pb on pb.id = link.port_b_id
                join devices da on da.id = pa.device_id
                join devices db on db.id = pb.device_id
                where link.rack_id = ? and link.status = 'CONNECTED'
                order by link.detected_at desc, link.id desc
                """,
            rackId
        );
    }

    @Transactional
    public Map<String, Object> createPlannedLink(Long rackId, Long portAId, Long portBId, Long infoPointId, String label) {
        Map<String, Object> link = createPlannedLinkRecord(
            rackId,
            portAId,
            portBId,
            infoPointId,
            "MANUAL",
            null,
            label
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
        return createPlannedLinkRecord(rackId, portAId, portBId, infoPointId, "STATIC", staticLinkId, label);
    }

    public EndpointPair validatePlannedLink(Long rackId, Long portAId, Long portBId, Long infoPointId) {
        validateEndpointPair(portAId, portBId, Set.of());
        validateRackPorts(rackId, portAId, portBId);
        EndpointPair endpoints = normalizeSwitchPatchEndpoints(portAId, portBId);
        validateInfoPoint(rackId, endpoints.panelPortId(), infoPointId);
        Set<Long> occupied = new HashSet<>(jdbcTemplate.queryForList(
            """
                select port_id
                from (
                    select port_a_id as port_id from planned_port_links where status = 'ACTIVE'
                    union all
                    select port_b_id as port_id from planned_port_links where status = 'ACTIVE'
                ) occupied_ports
                """,
            Long.class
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
        String label
    ) {
        EndpointPair endpoints = validatePlannedLink(rackId, portAId, portBId, infoPointId);
        Map<String, Object> link = jdbcTemplate.queryForMap(
            """
                insert into planned_port_links(
                    rack_id, port_a_id, port_b_id, info_point_id, source, static_link_id, link_label
                )
                values (?, ?, ?, ?, ?, ?, ?)
                returning *
                """,
            rackId,
            endpoints.switchPortId(),
            endpoints.panelPortId(),
            infoPointId,
            source,
            staticLinkId,
            label
        );
        publishSnapshot(rackId, "LINK_CHANGED", link);
        return link;
    }

    public List<Map<String, Object>> availableInfoPoints(
        Long rackId,
        Long panelPortId,
        Long floorId,
        Long roomId
    ) {
        if (floorId == null) {
            throw badRequest("请选择楼层");
        }
        Long buildingId = panelBuildingId(rackId, panelPortId);
        List<Object> args = new ArrayList<>();
        args.add(buildingId);
        args.add(floorId);
        String roomFilter = "";
        if (roomId != null) {
            roomFilter = " and info_point.room_id = ?";
            args.add(roomId);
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
                  and floor.id = ?
                  and info_point.status = 'ACTIVE'
                  and not exists (
                    select 1 from planned_port_links occupied
                    where occupied.info_point_id = info_point.id and occupied.status = 'ACTIVE'
                  )
                """ + roomFilter + " order by room.name, info_point.code",
            args.toArray()
        );
    }

    @Transactional
    public void deletePlannedLink(Long rackId, Long linkId) {
        List<Map<String, Object>> existing = jdbcTemplate.queryForList(
            "select source, static_link_id from planned_port_links where id = ? and rack_id = ? and status = 'ACTIVE'",
            linkId,
            rackId
        );
        if (existing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        int updated = jdbcTemplate.update(
            "update planned_port_links set status = 'INACTIVE', updated_at = now() where id = ? and rack_id = ? and status = 'ACTIVE'",
            linkId,
            rackId
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        Object staticLinkId = existing.get(0).get("static_link_id");
        if ("STATIC".equals(String.valueOf(existing.get(0).get("source"))) && staticLinkId instanceof Number number) {
            jdbcTemplate.update(
                "update static_links set status = 'INACTIVE', updated_at = now() where id = ? and status = 'ACTIVE'",
                number.longValue()
            );
        }
        publishSnapshot(rackId, "LINK_CHANGED", Map.of("id", linkId, "status", "INACTIVE"));
    }

    @Transactional
    public Map<String, Object> applyDiscoveryEvent(LinkDiscoveryAdapter.DiscoveryEvent event) {
        validateEndpointPair(event.portAId(), event.portBId(), Set.of());
        validateRackPorts(event.rackId(), event.portAId(), event.portBId());
        Map<String, Object> link;
        if ("DISCONNECT".equals(event.action())) {
            jdbcTemplate.update(
                """
                    update actual_port_links
                    set status = 'DISCONNECTED', disconnected_at = now(), updated_at = now()
                    where rack_id = ? and status = 'CONNECTED'
                      and ((port_a_id = ? and port_b_id = ?) or (port_a_id = ? and port_b_id = ?))
                    """,
                event.rackId(),
                event.portAId(),
                event.portBId(),
                event.portBId(),
                event.portAId()
            );
            link = Map.of(
                "rack_id", event.rackId(),
                "port_a_id", event.portAId(),
                "port_b_id", event.portBId(),
                "status", "DISCONNECTED"
            );
        } else {
            jdbcTemplate.update(
                """
                    update actual_port_links
                    set status = 'DISCONNECTED', disconnected_at = now(), updated_at = now()
                    where rack_id = ? and status = 'CONNECTED'
                      and (port_a_id in (?, ?) or port_b_id in (?, ?))
                    """,
                event.rackId(),
                event.portAId(),
                event.portBId(),
                event.portAId(),
                event.portBId()
            );
            link = jdbcTemplate.queryForMap(
                """
                    insert into actual_port_links(
                        rack_id, port_a_id, port_b_id, detected_by, confidence,
                        adapter_online, status, detected_at, metadata
                    )
                    values (?, ?, ?, ?, ?, ?, 'CONNECTED', now(), ?)
                    returning *
                    """,
                event.rackId(),
                event.portAId(),
                event.portBId(),
                event.detectedBy(),
                event.confidence(),
                event.adapterOnline(),
                event.metadata()
            );
        }
        List<PortStatusView> statuses = statusService.statusesForRack(event.rackId());
        List<PortStatusView> changed = statuses.stream()
            .filter(status -> status.portId().equals(event.portAId()) || status.portId().equals(event.portBId()))
            .toList();
        changed.forEach(status -> eventPublisher.publish(event.rackId(), "PORT_STATUS_CHANGED", status));
        eventPublisher.publish(event.rackId(), "RACK_STATUS_SNAPSHOT", statuses);
        changed.stream().filter(status -> status.state() == PortLinkState.ERROR).findFirst().ifPresent(status -> {
            String message = "实际连接与规划不一致：端口 " + status.portId();
            alertService.createAlert("ILLEGAL_PATCH", "critical", "PORT", status.portId(), "端口链路异常", message);
            eventPublisher.publish(event.rackId(), "LINK_ERROR_ALARM", Map.of("portId", status.portId(), "message", message));
        });
        return Map.of("link", link, "statuses", changed);
    }

    public void validateEndpointPair(Long portAId, Long portBId, Set<Long> occupiedEndpoints) {
        if (portAId == null || portBId == null) {
            throw badRequest("请选择两个端口");
        }
        if (portAId.equals(portBId)) {
            throw badRequest("链路两端不能是同一个端口");
        }
        if (occupiedEndpoints.contains(portAId) || occupiedEndpoints.contains(portBId)) {
            throw badRequest("规划链路端口已被其他活动链路占用");
        }
    }

    public void validateLinkTypePair(String linkType, String deviceTypeA, String deviceTypeB) {
        String type = normalize(linkType);
        String a = normalize(deviceTypeA);
        String b = normalize(deviceTypeB);
        boolean hasDtu = isDtu(a) || isDtu(b);
        boolean hasSwitch = isSwitch(a) || isSwitch(b);
        boolean hasPatch = isPatchPanel(a) || isPatchPanel(b);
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
                select count(*)
                from ports p
                join devices d on d.id = p.device_id
                join racks rack on rack.id = d.rack_id
                join rooms room on room.id = rack.room_id
                join floors floor on floor.id = room.floor_id
                join buildings building on building.id = floor.building_id
                where rack.id = ?
                  and p.id in (?, ?)
                  and rack.status = 'ACTIVE'
                  and d.status = 'ACTIVE'
                  and d.profile_status = 'READY'
                  and upper(coalesce(p.status, 'FREE')) not in ('INACTIVE', 'DISABLED')
                """,
            Integer.class,
            rackId,
            portAId,
            portBId
        );
        if (count == null || count != 2) {
            throw badRequest("端口、设备、机柜或所属位置不存在、未启用或不属于当前机柜");
        }
    }

    private EndpointPair normalizeSwitchPatchEndpoints(Long portAId, Long portBId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select p.id,
                       coalesce(p.port_type, '') as port_type,
                       coalesce(d.device_type, '') as device_type
                from ports p
                join devices d on d.id = p.device_id
                where p.id in (?, ?)
                order by p.id
                """,
            portAId,
            portBId
        );
        if (rows.size() != 2) {
            throw badRequest("端口不存在，请刷新后重新选择");
        }
        rows.forEach(row -> {
            String portType = normalize(String.valueOf(row.get("port_type")));
            if (StringUtils.hasText(portType) && !portType.contains("RJ45") && !portType.contains("GE")) {
                throw badRequest("机柜链路只支持 RJ45 端口");
            }
        });
        Map<String, Object> first = rows.stream()
            .filter(row -> ((Number) row.get("id")).longValue() == portAId)
            .findFirst()
            .orElseThrow(() -> badRequest("端口不存在，请刷新后重新选择"));
        Map<String, Object> second = rows.stream()
            .filter(row -> ((Number) row.get("id")).longValue() == portBId)
            .findFirst()
            .orElseThrow(() -> badRequest("端口不存在，请刷新后重新选择"));
        String firstType = String.valueOf(first.get("device_type"));
        String secondType = String.valueOf(second.get("device_type"));
        validateLinkTypePair("SWITCH_PATCH", firstType, secondType);
        return isSwitch(normalize(firstType))
            ? new EndpointPair(portAId, portBId)
            : new EndpointPair(portBId, portAId);
    }

    private void validateInfoPoint(Long rackId, Long panelPortId, Long infoPointId) {
        if (infoPointId == null) {
            throw badRequest("请选择一个可用信息点");
        }
        Long buildingId = panelBuildingId(rackId, panelPortId);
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
                  )
                """,
            Integer.class,
            infoPointId,
            buildingId
        );
        if (count == null || count != 1) {
            throw badRequest("信息点不存在、未启用、已被占用或不属于配线架所在楼栋");
        }
    }

    private Long panelBuildingId(Long rackId, Long panelPortId) {
        List<Long> buildingIds = jdbcTemplate.queryForList(
            """
                select floor.building_id
                from ports port
                join devices device on device.id = port.device_id
                join racks rack on rack.id = device.rack_id
                join rooms room on room.id = rack.room_id
                join floors floor on floor.id = room.floor_id
                where rack.id = ?
                  and port.id = ?
                  and rack.status = 'ACTIVE'
                  and device.status = 'ACTIVE'
                  and device.profile_status = 'READY'
                  and upper(coalesce(port.status, 'FREE')) not in ('INACTIVE', 'DISABLED')
                  and (
                    upper(coalesce(device.device_type, '')) like '%PATCH%'
                    or upper(coalesce(device.device_type, '')) like '%PANEL%'
                    or coalesce(device.device_type, '') like '%配线%'
                  )
                """,
            Long.class,
            rackId,
            panelPortId
        );
        if (buildingIds.size() != 1) {
            throw badRequest("所选配线架端口不存在或不属于当前机柜");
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

    private void publishSnapshot(Long rackId, String eventType, Object eventData) {
        eventPublisher.publish(rackId, eventType, eventData);
        eventPublisher.publish(rackId, "RACK_STATUS_SNAPSHOT", statusService.statusesForRack(rackId));
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record EndpointPair(Long switchPortId, Long panelPortId) {
    }
}
