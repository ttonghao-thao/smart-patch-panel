package com.smartpatch.panel.rack;

import com.smartpatch.panel.phase2.AlertService;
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
                select link.*, pa.name as port_a_name, pb.name as port_b_name,
                       da.name as device_a_name, db.name as device_b_name
                from planned_port_links link
                join ports pa on pa.id = link.port_a_id
                join ports pb on pb.id = link.port_b_id
                join devices da on da.id = pa.device_id
                join devices db on db.id = pb.device_id
                where link.rack_id = ? and link.status = 'ACTIVE'
                order by link.id
                """,
            rackId
        );
    }

    public List<Map<String, Object>> actualLinks(Long rackId) {
        return jdbcTemplate.queryForList(
            """
                select link.*, pa.name as port_a_name, pb.name as port_b_name,
                       da.name as device_a_name, db.name as device_b_name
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
    public Map<String, Object> createPlannedLink(Long rackId, Long portAId, Long portBId, String label) {
        return createPlannedLink(rackId, portAId, portBId, label, "SWITCH_PATCH");
    }

    @Transactional
    public Map<String, Object> createPlannedLink(Long rackId, Long portAId, Long portBId, String label, String linkType) {
        validateEndpointPair(portAId, portBId, Set.of());
        validateRackPorts(rackId, portAId, portBId);
        validatePortBusinessType(portAId, portBId, linkType);
        Set<Long> occupied = new HashSet<>(jdbcTemplate.queryForList(
            """
                select port_id
                from (
                    select port_a_id as port_id from planned_port_links where rack_id = ? and status = 'ACTIVE'
                    union all
                    select port_b_id as port_id from planned_port_links where rack_id = ? and status = 'ACTIVE'
                ) occupied_ports
                """,
            Long.class,
            rackId,
            rackId
        ));
        validateEndpointPair(portAId, portBId, occupied);
        Map<String, Object> link = jdbcTemplate.queryForMap(
            """
                insert into planned_port_links(rack_id, port_a_id, port_b_id, link_label)
                values (?, ?, ?, ?)
                returning *
                """,
            rackId,
            portAId,
            portBId,
            label
        );
        publishSnapshot(rackId, "LINK_CHANGED", link);
        return link;
    }

    @Transactional
    public void deletePlannedLink(Long rackId, Long linkId) {
        int updated = jdbcTemplate.update(
            "update planned_port_links set status = 'INACTIVE', updated_at = now() where id = ? and rack_id = ? and status = 'ACTIVE'",
            linkId,
            rackId
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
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
        if ("DTU_SWITCH".equals(type)) {
            if (!(hasDtu && hasSwitch) || hasPatch) {
                throw badRequest("DTU 链路只能连接 DTU 端口和交换机 RJ45 端口");
            }
            return;
        }
        if ("SWITCH_PATCH".equals(type)) {
            if (!(hasSwitch && hasPatch) || hasDtu) {
                throw badRequest("交换机-配线架链路只能连接交换机端口和电子配线架端口");
            }
            return;
        }
        throw badRequest("链路类型必须是 DTU_SWITCH 或 SWITCH_PATCH");
    }

    private void validateRackPorts(Long rackId, Long portAId, Long portBId) {
        Integer count = jdbcTemplate.queryForObject(
            """
                select count(*)
                from ports p
                join devices d on d.id = p.device_id
                where d.rack_id = ? and p.id in (?, ?)
                """,
            Integer.class,
            rackId,
            portAId,
            portBId
        );
        if (count == null || count != 2) {
            throw badRequest("端口不存在或不属于当前机柜");
        }
    }

    private void validatePortBusinessType(Long portAId, Long portBId, String linkType) {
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
        validateLinkTypePair(
            linkType,
            String.valueOf(rows.get(0).get("device_type")),
            String.valueOf(rows.get(1).get("device_type"))
        );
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
}
