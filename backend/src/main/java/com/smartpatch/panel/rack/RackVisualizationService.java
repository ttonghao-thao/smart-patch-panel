package com.smartpatch.panel.rack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RackVisualizationService {

    static final int PANEL_IMAGE_WIDTH = 2172;
    static final int PANEL_IMAGE_HEIGHT = 724;
    static final int RACK_FRONT_WIDTH = 1000;
    static final int RACK_FRONT_HEIGHT = 120;
    private static final String RACK_FRONT_SUFFIX = "-rack-front";

    private final JdbcTemplate jdbcTemplate;
    private final PortLinkStatusService statusService;
    private final PortTopologyService topologyService;

    public Map<String, Object> visualization(Long rackId) {
        return visualization(rackId, null);
    }

    public Map<String, Object> visualization(Long rackId, java.util.Set<Object> emittedLinks) {
        Map<String, Object> rack = jdbcTemplate.queryForMap(
            """
                select rack.id, rack.room_id as "roomId", room.name as "roomName",
                       floor.id as "floorId", floor.name as "floorName",
                       building.id as "buildingId", building.name as "buildingName",
                       scope.default_dtu_id as "defaultManagementDomainId", scope.domain_label as "domainLabel",
                       rack.code, rack.name, rack.capacity_u as "capacityU",
                       rack.status, rack.rack_side as "rackSide", rack.display_order as "displayOrder",
                       rack.width_mm as "widthMm", rack.depth_mm as "depthMm", rack.height_mm as "heightMm", rack.remark
                from racks rack join rack_domains scope on scope.rack_id=rack.id
                left join rooms room on room.id = rack.room_id
                left join floors floor on floor.id = room.floor_id
                left join buildings building on building.id = floor.building_id
                where rack.id = ?
                """,
            rackId
        );
        var sources = jdbcTemplate.queryForList(
            "select dtu_id,sources from dtu_rack_scope where rack_id=? order by dtu_id", rackId);
        rack.put("managementRelationSources", sources);
        rack.put("managementDomainIds", sources.stream().map(item -> item.get("dtu_id")).toList());
        List<Map<String, Object>> devices = jdbcTemplate.queryForList(
            """
                select exists(select from rack_route_devices rd where rd.id=d.id) as "routeEligible",
                       d.id, d.rack_id as "rackId", d.device_id as "deviceId",
                       d.device_type as "deviceType", (dtype.builtin = false) as "genericDevice", d.source_type as "sourceType", d.customer_id as "customerId",
                       owner.dtu_id as "controllingDtuId",
                       d.vendor, d.model, d.model_id as "modelId",
                       d.ip_address as "ipAddress",
                       d.snmp_version as "snmpVersion", d.snmp_community as "snmpCommunity",
                       d.start_u as "startU", coalesce(dm.u_height, d.u_height) as "uHeight", d.depth_mm as "depthMm", d.status,
                       owner.dtu_id as "dtuControllerId", controller.code as "dtuCode"
                from devices d
                left join panel_asset_ownership owner on owner.device_id=d.id
                left join dtu_controllers controller on controller.id=owner.dtu_id
                left join device_models dm on dm.id = d.model_id
                left join device_types dtype on dtype.code = d.device_type
                where d.rack_id = ?
                order by d.start_u desc, d.id
                """,
            rackId
        );
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (emittedLinks != null || auth == null || auth.getAuthorities().stream().noneMatch(a ->
            "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_SUPER_ADMIN".equals(a.getAuthority()))) {
            devices.forEach(d -> d.remove("snmpCommunity"));
        }
        List<PortStatusView> statuses = statusService.statusesForRack(rackId);
        List<Map<String, Object>> deviceDetails = new ArrayList<>();
        for (Map<String, Object> device : devices) {
            Long deviceId = number(device.get("id"));
            Long modelId = number(device.get("modelId"));
            List<Map<String, Object>> ports = jdbcTemplate.queryForList(
                """
                    select p.*,
                           exists (
                             select 1
                             from static_link_nodes n
                             join static_links static_link on static_link.id = n.static_link_id
                              where n.node_type in ('SWITCH_PORT', 'PATCH_PANEL_PORT', 'IDF_PATCH_PORT', 'SWITCH_PATCH_PORT')
                               and n.ref_id = p.id
                               and static_link.status = 'ACTIVE'
                           ) as in_static_link,
                           (select count(*) from alerts a
                             where a.source_type = 'PORT' and a.source_id = p.id and a.status = 'unhandled') as alert_count
                    from ports p
                    left join device_model_ports linked_template on linked_template.id = p.model_port_id
                    where p.device_id = ?
                      and (
                        p.model_port_id is not null
                        or not exists (
                          select 1 from device_model_ports available_template
                          where available_template.model_id = ? and available_template.visual_role = 'PORT'
                        )
                      )
                    order by linked_template.row_no, linked_template.port_order, p.id
                    """,
                deviceId,
                modelId
            );
            mergeStatuses(ports, statuses);
            List<Map<String, Object>> modelPorts = modelId == null ? List.of() : jdbcTemplate.queryForList(
                """
                    select id, model_id, port_name, port_type, port_order, row_no, col_no,
                           x_percent, y_percent, width_percent, height_percent,
                           original_width, original_height, x_px, y_px, width_px, height_px,
                           x_ratio, y_ratio, width_ratio, height_ratio,
                           indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role, status
                    from device_model_ports
                    where model_id = ? and visual_role = 'PORT'
                    order by row_no, port_order, id
                    """,
                modelId
            );
            applyTemplateGeometry(ports, modelPorts);
            Map<String, Object> model = modelId == null ? Map.of() : jdbcTemplate.queryForList(
                "select * from device_models where id = ?",
                modelId
            ).stream().findFirst().orElse(Map.of());
            model = withImageAliases(model);
            Map<String, Object> detail = new HashMap<>();
            detail.put("device", device);
            detail.put("ports", ports);
            detail.put("modelPorts", modelPorts);
            detail.put("model", model);
            deviceDetails.add(detail);
        }
        return Map.of(
            "rack", rack,
            "devices", devices,
            "deviceDetails", deviceDetails,
            "plannedLinks", topologyService.plannedLinks(rackId).stream()
                .filter(link -> emittedLinks == null || emittedLinks.add(link.get("id"))).toList(),
            "portStatuses", statuses,
            "alerts", jdbcTemplate.queryForList(
                """
                    select *
                    from alerts
                    where status = 'unhandled'
                      and (
                        (source_type = 'RACK' and source_id = ?)
                        or (source_type = 'DEVICE' and source_id in (select id from devices where rack_id = ?))
                        or (source_type = 'PORT' and source_id in (
                          select p.id from ports p join devices d on d.id = p.device_id where d.rack_id = ?
                        ))
                      )
                    order by last_seen_at desc
                    limit 50
                    """,
                rackId,
                rackId,
                rackId
            )
        );
    }

    void mergeStatuses(List<Map<String, Object>> ports, List<PortStatusView> statuses) {
        Map<Long, PortStatusView> byPort = statuses.stream()
            .collect(Collectors.toMap(PortStatusView::portId, Function.identity()));
        for (Map<String, Object> port : ports) {
            PortStatusView status = byPort.get(number(port.get("id")));
            if (status == null) {
                port.put("link_state", PortLinkState.IDLE.name());
                port.put("adapter_online", true);
                continue;
            }
            port.put("link_state", status.state().name());
            port.put("rfid", status.rfid());
            port.put("planned_peer_id", status.plannedPeerId());
            port.put("planned_link_id", status.plannedLinkId());
            port.put("verification_state", status.state().name());
            port.put("verification_reason_code", status.reasonCode());
        }
    }

    private void applyTemplateGeometry(List<Map<String, Object>> ports, List<Map<String, Object>> modelPorts) {
        Map<String, Map<String, Object>> templatesByName = modelPorts.stream()
            .filter(template -> template.get("port_name") != null)
            .collect(Collectors.toMap(
                template -> normalizeName(template.get("port_name")),
                Function.identity(),
                (first, ignored) -> first
            ));
        Map<Long, Map<String, Object>> templatesById = modelPorts.stream()
            .filter(template -> template.get("id") instanceof Number)
            .collect(Collectors.toMap(
                template -> number(template.get("id")),
                Function.identity(),
                (first, ignored) -> first
            ));
        List<Map<String, Object>> usedTemplates = new ArrayList<>();
        for (int index = 0; index < ports.size(); index++) {
            Map<String, Object> port = ports.get(index);
            Map<String, Object> template = templateForPort(port, modelPorts, templatesById, templatesByName, usedTemplates, index);
            if (!template.isEmpty()) {
                usedTemplates.add(template);
            }
            port.put("port_index", index + 1);
            port.put("row_no", template.getOrDefault("row_no", index / 24 + 1));
            port.put("col_no", template.getOrDefault("col_no", index % 24 + 1));
            port.put("x_percent", template.getOrDefault("x_percent", ((index % 24) + 1) * 100.0 / Math.min(Math.max(ports.size(), 1), 24)));
            port.put("y_percent", template.getOrDefault("y_percent", ports.size() > 24 && index >= 24 ? 68 : 35));
            port.put("width_percent", template.getOrDefault("width_percent", 2.4));
            port.put("height_percent", template.getOrDefault("height_percent", 18));
            port.put("original_width", template.getOrDefault("original_width", PANEL_IMAGE_WIDTH));
            port.put("original_height", template.getOrDefault("original_height", PANEL_IMAGE_HEIGHT));
            port.put("x_px", template.get("x_px"));
            port.put("y_px", template.get("y_px"));
            port.put("width_px", template.get("width_px"));
            port.put("height_px", template.get("height_px"));
            port.put("x_ratio", template.get("x_ratio"));
            port.put("y_ratio", template.get("y_ratio"));
            port.put("width_ratio", template.get("width_ratio"));
            port.put("height_ratio", template.get("height_ratio"));
            port.put("indicator_x_percent", template.get("indicator_x_percent"));
            port.put("indicator_y_percent", template.get("indicator_y_percent"));
            port.put("indicator_size_percent", template.get("indicator_size_percent"));
            putOriginalCoordinates(port);
            putRatios(port);
            removePercentFields(port);
            port.put("visual_role", template.getOrDefault("visual_role", "PORT"));
        }
    }

    private Map<String, Object> withImageAliases(Map<String, Object> model) {
        if (model.isEmpty()) {
            return model;
        }
        Map<String, Object> result = new HashMap<>(model);
        Object imageUrl = model.get("panel_image_url");
        result.put("originalImageUrl", imageUrl);
        result.put("rackFrontImageUrl", rackFrontImageUrl(imageUrl == null ? "" : String.valueOf(imageUrl)));
        result.put("standard_width", RACK_FRONT_WIDTH);
        Long configuredUHeight = number(model.get("u_height"));
        int uHeight = configuredUHeight == null ? 1 : configuredUHeight.intValue();
        result.put("standard_height", RACK_FRONT_HEIGHT * Math.max(1, uHeight));
        return result;
    }

    private String rackFrontImageUrl(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank() || imageUrl.contains(RACK_FRONT_SUFFIX)) {
            return imageUrl;
        }
        if (imageUrl.startsWith("/device-panels/")) {
            return imageUrl;
        }
        if (imageUrl.startsWith("/uploads/device-panels/")) {
            String fileName = imageUrl.substring("/uploads/device-panels/".length());
            int dot = fileName.lastIndexOf('.');
            String rackFrontFile = dot <= 0
                ? fileName + RACK_FRONT_SUFFIX + ".png"
                : fileName.substring(0, dot) + RACK_FRONT_SUFFIX + ".png";
            return "/uploads/device-panels/" + rackFrontFile;
        }
        return imageUrl;
    }

    private Map<String, Object> templateForPort(
        Map<String, Object> port,
        List<Map<String, Object>> modelPorts,
        Map<Long, Map<String, Object>> templatesById,
        Map<String, Map<String, Object>> templatesByName,
        List<Map<String, Object>> usedTemplates,
        int index
    ) {
        Map<String, Object> byId = templatesById.get(number(port.get("model_port_id")));
        if (byId != null && !usedTemplates.contains(byId)) {
            return byId;
        }
        Map<String, Object> byName = templatesByName.get(normalizeName(port.get("port_name")));
        if (byName != null && !usedTemplates.contains(byName)) {
            return byName;
        }
        if (index < modelPorts.size() && !usedTemplates.contains(modelPorts.get(index))) {
            return modelPorts.get(index);
        }
        return Map.of();
    }

    private String normalizeName(Object value) {
        return value == null ? "" : String.valueOf(value).trim().toUpperCase(java.util.Locale.ROOT);
    }

    private void putOriginalCoordinates(Map<String, Object> port) {
        double originalWidth = percentValue(port.get("original_width"), PANEL_IMAGE_WIDTH);
        double originalHeight = percentValue(port.get("original_height"), PANEL_IMAGE_HEIGHT);
        Double storedXRatio = nullableNumber(port.get("x_ratio"));
        Double storedYRatio = nullableNumber(port.get("y_ratio"));
        Double storedWidthRatio = nullableNumber(port.get("width_ratio"));
        Double storedHeightRatio = nullableNumber(port.get("height_ratio"));
        double width = storedWidthRatio == null
            ? valueOrDefault(port.get("width_px"), percentValue(port.get("width_percent"), 2.4) * originalWidth / 100.0)
            : storedWidthRatio * originalWidth;
        double height = storedHeightRatio == null
            ? valueOrDefault(port.get("height_px"), percentValue(port.get("height_percent"), 18.0) * originalHeight / 100.0)
            : storedHeightRatio * originalHeight;
        double x = storedXRatio == null
            ? valueOrDefault(port.get("x_px"), percentValue(port.get("x_percent"), 50.0) * originalWidth / 100.0 - width / 2.0)
            : storedXRatio * originalWidth;
        double y = storedYRatio == null
            ? valueOrDefault(port.get("y_px"), percentValue(port.get("y_percent"), 50.0) * originalHeight / 100.0 - height / 2.0)
            : storedYRatio * originalHeight;
        double centerX = x + width / 2.0;
        double centerY = y + height / 2.0;
        port.put("image_width", originalWidth);
        port.put("image_height", originalHeight);
        port.put("originalWidth", originalWidth);
        port.put("originalHeight", originalHeight);
        port.put("center_x", decimal(centerX));
        port.put("center_y", decimal(centerY));
        port.put("width", decimal(width));
        port.put("height", decimal(height));
        port.put("x", decimal(x));
        port.put("y", decimal(y));
        if (port.get("indicator_x_percent") != null) {
            port.put("indicator_center_x", decimal(percentValue(port.get("indicator_x_percent"), 0.0) * originalWidth / 100.0));
        }
        if (port.get("indicator_y_percent") != null) {
            port.put("indicator_center_y", decimal(percentValue(port.get("indicator_y_percent"), 0.0) * originalHeight / 100.0));
        }
    }

    private void putRatios(Map<String, Object> port) {
        double originalWidth = percentValue(port.get("original_width"), PANEL_IMAGE_WIDTH);
        double originalHeight = percentValue(port.get("original_height"), PANEL_IMAGE_HEIGHT);
        double x = valueOrDefault(port.get("x_px"), percentValue(port.get("x_percent"), 50.0) * originalWidth / 100.0
            - percentValue(port.get("width_percent"), 2.4) * originalWidth / 200.0);
        double y = valueOrDefault(port.get("y_px"), percentValue(port.get("y_percent"), 50.0) * originalHeight / 100.0
            - percentValue(port.get("height_percent"), 18.0) * originalHeight / 200.0);
        double widthRatio = valueOrDefault(port.get("width_ratio"), percentValue(port.get("width_percent"), 2.4) / 100.0);
        double heightRatio = valueOrDefault(port.get("height_ratio"), percentValue(port.get("height_percent"), 18.0) / 100.0);
        port.put("originalWidth", originalWidth);
        port.put("originalHeight", originalHeight);
        port.put("xRatio", ratioDecimal(valueOrDefault(port.get("x_ratio"), x / originalWidth)));
        port.put("yRatio", ratioDecimal(valueOrDefault(port.get("y_ratio"), y / originalHeight)));
        port.put("widthRatio", ratioDecimal(widthRatio));
        port.put("heightRatio", ratioDecimal(heightRatio));
    }

    private void removePercentFields(Map<String, Object> port) {
        port.remove("x_percent");
        port.remove("y_percent");
        port.remove("width_percent");
        port.remove("height_percent");
        port.remove("indicator_x_percent");
        port.remove("indicator_y_percent");
        port.remove("indicator_size_percent");
    }

    private Double nullableNumber(Object value) {
        return value == null ? null : ((Number) value).doubleValue();
    }

    private double percentValue(Object value, double fallback) {
        return value == null ? fallback : ((Number) value).doubleValue();
    }

    private double valueOrDefault(Object value, double fallback) {
        return value == null ? fallback : ((Number) value).doubleValue();
    }

    private double decimal(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double ratioDecimal(double value) {
        return Math.round(Math.max(0.0, Math.min(1.0, value)) * 100000000.0) / 100000000.0;
    }

    private Long number(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
