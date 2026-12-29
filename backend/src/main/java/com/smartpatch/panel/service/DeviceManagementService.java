package com.smartpatch.panel.service;

import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The device page is an asset-management read model. MQTT tables retain protocol
 * ownership and runtime state; {@code devices} remains the source of asset
 * profile and physical placement.
 */
@Service
@RequiredArgsConstructor
public class DeviceManagementService {

    private final JdbcTemplate jdbcTemplate;
    private final DevicePortProvisioningService devicePortProvisioningService;

    public Map<String, Object> overview(String keyword, String customerId, Long rackId, String profileStatus, String online) {
        StringBuilder sql = new StringBuilder("""
            select d.id as \"id\", d.device_id as \"deviceId\", d.device_type as \"deviceType\",
                   d.source_type as \"sourceType\", d.customer_id as \"customerId\",
                   d.profile_status as \"profileStatus\", d.model_id as \"modelId\", d.model as \"model\",
                   d.ip_address as \"ipAddress\", d.snmp_version as \"snmpVersion\",
                   d.snmp_community as \"snmpCommunity\",
                   sw.collection_status as "collectionStatus", sw.last_successful_poll_at as "lastSuccessfulPollAt",
                   scope.domain_label as "defaultDomain",scope.default_dtu_id as "defaultManagementDomainId",
                   scope.domains as "managementDomains",parent_dtu.code as "controllingDtuCode",
                   d.start_u as \"startU\", coalesce(dm.u_height, d.u_height) as \"uHeight\",
                   d.rack_id as \"rackId\", d.status as \"assetStatus\",
                   dm.model_code as \"modelCode\", dm.port_count as \"portCount\", dm.u_height as \"modelUHeight\",
                   brand.name as \"brandName\",
                   rack.code as \"rackCode\", rack.name as \"rackName\", room.code as \"roomCode\",
                   room.name as \"roomName\", floor.floor_no as \"floorNo\", floor.name as \"floorName\",
                   building.code as \"buildingCode\", building.name as \"buildingName\",
                   dtu.id as \"dtuControllerId\", dtu.code as \"dtuCode\",
                   dtu.online_status as \"dtuOnlineStatus\", dtu.archived as \"dtuArchived\",
                   dtu.default_panel_model_id as \"defaultPanelModelId\",
                   default_model.model_code as \"defaultPanelModelCode\",
                   panel.dtu_id as \"parentDtuControllerId\", parent_device.device_id as \"parentDtuDeviceId\",
                   panel.panel_id as \"panelId\", panel.address as \"modbusAddress\",
                   registered.position as \"chainPosition\", panel.communication as \"communication\", (panel.communication='ONLINE') as \"panelOnline\",
                   coalesce(seq.abnormal,false) as \"positionAbnormal\",
                   panel.active as \"panelActive\", panel.last_seen_at as \"lastSeenAt\"
            from devices d
            left join nms_switches sw on sw.device_id = d.id and d.device_type = 'SWITCH'
            left join device_models dm on dm.id = d.model_id
            left join device_brands brand on brand.id = dm.brand_id
            left join racks rack on rack.id = d.rack_id
            left join rack_domains scope on scope.rack_id=d.rack_id
            left join rooms room on room.id = rack.room_id
            left join floors floor on floor.id = room.floor_id
            left join buildings building on building.id = floor.building_id
            left join dtu_controllers dtu on dtu.device_id = d.id and dtu.archived = false
            left join device_models default_model on default_model.id = dtu.default_panel_model_id
            left join panel_asset_ownership panel on panel.device_id = d.id
            left join dtu_panels registered on registered.id = panel.id
            left join dtu_controllers parent_dtu on parent_dtu.id = panel.dtu_id
            left join devices parent_device on parent_device.id = parent_dtu.device_id
            left join (
                select a.dtu_id, count(distinct p.position) <> count(*) or min(p.position) <> 1
                    or max(p.position) <> count(*) as abnormal
                from panel_ownership_candidates a join dtu_panels p on p.id=a.id
                where a.active group by a.dtu_id
            ) seq on seq.dtu_id = coalesce(dtu.id, panel.dtu_id)
            where true
            """);
        List<Object> args = new ArrayList<>();
        if (hasText(keyword)) {
            sql.append(" and lower(concat_ws(' ', d.device_id, d.customer_id, dm.model_code, rack.code, rack.name)) like ?");
            args.add("%" + keyword.trim().toLowerCase() + "%");
        }
        if (hasText(customerId)) {
            sql.append(" and d.customer_id = ?");
            args.add(customerId.trim());
        }
        if (rackId != null) {
            sql.append(' ').append("""
                and (d.rack_id = ? or (d.device_type = 'DTU' and exists (
                    select 1 from panel_asset_ownership selected_panel
                    join devices selected_device on selected_device.id = selected_panel.device_id
                    where selected_panel.dtu_id = dtu.id and selected_device.rack_id = ?
                )))
                """);
            args.add(rackId);
            args.add(rackId);
        }
        if (hasText(profileStatus)) {
            sql.append(" and d.profile_status = ?");
            args.add(profileStatus.trim().toUpperCase());
        }
        if ("ONLINE".equalsIgnoreCase(online)) {
            sql.append(' ').append("""
                and ((d.device_type = 'DTU' and (dtu.online_status = 'ONLINE' or exists (
                    select 1 from panel_asset_ownership online_panel where online_panel.dtu_id = dtu.id and online_panel.communication = 'ONLINE'
                ))) or (d.device_type = 'ELECTRONIC_PATCH_PANEL' and panel.communication='ONLINE'))
                """);
        } else if ("OFFLINE".equalsIgnoreCase(online)) {
            sql.append(' ').append("""
                and ((d.device_type = 'DTU' and (dtu.online_status = 'OFFLINE' or exists (
                    select 1 from panel_asset_ownership offline_panel where offline_panel.dtu_id = dtu.id and offline_panel.communication='OFFLINE'
                ))) or (d.device_type = 'ELECTRONIC_PATCH_PANEL' and panel.communication='OFFLINE'))
                """);
        }
        sql.append(" order by d.customer_id nulls first, d.device_type, d.device_id, registered.position nulls last");

        List<Map<String, Object>> records = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        Map<Long, Map<String, Object>> groupsByController = new LinkedHashMap<>();
        List<Map<String, Object>> switches = new ArrayList<>();
        List<Map<String, Object>> cableManagers = new ArrayList<>();
        List<Map<String, Object>> orphanPanels = new ArrayList<>();
        for (Map<String, Object> record : records) {
            Map<String, Object> asset = asset(record);
            String type = string(record.get("deviceType"));
            if ("SWITCH".equals(type)) {
                switches.add(asset);
            } else if ("CABLE_MANAGER".equals(type)) {
                cableManagers.add(asset);
            } else if ("DTU".equals(type)) {
                Long controllerId = number(record.get("dtuControllerId"));
                if (controllerId != null) {
                    Map<String, Object> group = groupsByController.computeIfAbsent(controllerId, ignored -> newGroup(record, asset));
                    group.put("dtu", asset);
                }
            } else if ("ELECTRONIC_PATCH_PANEL".equals(type)) {
                Long parentControllerId = number(record.get("parentDtuControllerId"));
                if (parentControllerId == null) {
                    orphanPanels.add(asset);
                } else {
                    Map<String, Object> group = groupsByController.computeIfAbsent(parentControllerId,
                        ignored -> newGroup(record, Map.of("deviceId", Objects.toString(record.get("parentDtuDeviceId"), "—"))));
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> panels = (List<Map<String, Object>>) group.get("panels");
                    panels.add(asset);
                }
            }
        }
        List<Map<String, Object>> groups = new ArrayList<>(groupsByController.values());
        groups.forEach(this::resolvePanelModelStatus);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary(records, groups, switches, orphanPanels));
        result.put("dtuGroups", groups);
        result.put("switches", switches);
        result.put("cableManagers", cableManagers);
        result.put("orphanPanels", orphanPanels);
        result.put("assets", records.stream().map(this::asset).toList());
        return result;
    }

    @Transactional
    public Map<String, Object> setPanelModel(Long dtuDeviceId, Long modelId) {
        Map<String, Object> model = requiredModel(modelId);
        String category = string(model.get("deviceCategory"));
        if (!"ELECTRONIC_PATCH_PANEL".equals(category)) {
            throw badRequest("目标型号必须属于配线架设备类型");
        }
        Map<String, Object> dtu = findDtu(dtuDeviceId);
        Long controllerId = number(dtu.get("controllerId"));
        List<Map<String, Object>> panels = jdbcTemplate.queryForList("""
            select d.id as \"id\", d.rack_id as \"rackId\", d.start_u as \"startU\", d.model_id as \"modelId\",
                   coalesce(current_model.port_count, 0) as \"portCount\"
            from dtu_panels panel
            join devices d on d.id = panel.device_id
            left join device_models current_model on current_model.id = d.model_id
            where panel.dtu_id = ? and panel.active = true
            order by panel.position nulls last, panel.id
            """, controllerId);
        validatePanelModelImpact(panels, number(model.get("uHeight")), number(model.get("portCount")));

        jdbcTemplate.update("update dtu_controllers set default_panel_model_id = ?, updated_at = now() where id = ?", modelId, controllerId);
        List<Long> updatedIds = new ArrayList<>();
        for (Map<String, Object> panel : panels) {
            Long deviceId = number(panel.get("id"));
            jdbcTemplate.update("""
                update devices
                set model_id = ?, model = ?, u_height = ?, profile_status = 'READY', updated_at = now()
                where id = ?
                """, modelId, string(model.get("modelCode")), number(model.get("uHeight")), deviceId);
            Device device = new Device();
            device.setId(deviceId);
            device.setModelId(modelId);
            devicePortProvisioningService.provisionMissingPorts(device);
            jdbcTemplate.update("""
                update nms_patch_panels
                set model_id = ?, port_count = ?, updated_at = now()
                where device_id = ?
                """, modelId, number(model.get("portCount")), deviceId);
            updatedIds.add(deviceId);
        }
        return Map.of(
            "dtuDeviceId", dtuDeviceId,
            "dtuId", dtu.get("dtuId"),
            "modelId", modelId,
            "modelCode", model.get("modelCode"),
            "affectedCount", updatedIds.size(),
            "affectedDeviceIds", updatedIds
        );
    }

    @Transactional
    public void inheritPanelModel(Long controllerId, Long panelDeviceId) {
        Long modelId = jdbcTemplate.query("select default_panel_model_id from dtu_controllers where id = ?", resultSet -> resultSet.next() ? resultSet.getObject(1, Long.class) : null, controllerId);
        if (modelId == null) {
            return;
        }
        Map<String, Object> model = requiredModel(modelId);
        jdbcTemplate.update("""
            update devices
            set model_id = ?, model = ?, u_height = ?, profile_status = 'READY', updated_at = now()
            where id = ? and device_type = 'ELECTRONIC_PATCH_PANEL'
            """, modelId, string(model.get("modelCode")), number(model.get("uHeight")), panelDeviceId);
        Device panel = new Device();
        panel.setId(panelDeviceId);
        panel.setModelId(modelId);
        devicePortProvisioningService.provisionMissingPorts(panel);
        jdbcTemplate.update("""
            update nms_patch_panels
            set model_id = ?, port_count = ?, updated_at = now()
            where device_id = ?
            """, modelId, number(model.get("portCount")), panelDeviceId);
    }

    private Map<String, Object> findDtu(Long dtuDeviceId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
            select controller.id as \"controllerId\", controller.code as \"dtuId\", controller.customer_id as \"customerId\"
            from dtu_controllers controller
            join devices device on device.id = controller.device_id
            where device.id = ? and device.device_type = 'DTU' and controller.archived = false
            """, dtuDeviceId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到有效的 MQTT DTU 资产");
        }
        return rows.get(0);
    }

    private Map<String, Object> requiredModel(Long modelId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
            select id as \"id\", model_code as \"modelCode\", device_category as \"deviceCategory\",
                   u_height as \"uHeight\", port_count as \"portCount\", panel_medium
            from device_models where id = ? and configuration_status = 'READY' for share
            """, modelId);
        if (rows.isEmpty()) {
            throw badRequest("所选设备型号不存在或尚未完成端口配置，请刷新后重试");
        }
        if ("FIBER".equals(rows.get(0).get("panel_medium"))) throw badRequest("光纤配线架暂不能绑定 DTU");
        return rows.get(0);
    }

    private void validatePanelModelImpact(List<Map<String, Object>> panels, Long targetUHeight, Long targetPortCount) {
        if (targetUHeight == null || targetUHeight < 1 || targetPortCount == null || targetPortCount < 1) {
            throw badRequest("配线架型号缺少有效 U 高度");
        }
        Set<Long> panelIds = panels.stream().map(row -> number(row.get("id"))).filter(Objects::nonNull).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        for (Map<String, Object> panel : panels) {
            Long panelId = number(panel.get("id"));
            Long currentPortCount = number(panel.get("portCount"));
            if (currentPortCount != null && currentPortCount > targetPortCount && hasActivePortLink(panelId)) {
                throw badRequest("配线架型号端口数减少会影响已有规划链路，无法批量更新");
            }
        }
        Map<Long, List<Map<String, Object>>> byRack = new HashMap<>();
        for (Map<String, Object> panel : panels) {
            Long rackId = number(panel.get("rackId"));
            if (rackId != null && number(panel.get("startU")) != null) {
                byRack.computeIfAbsent(rackId, ignored -> new ArrayList<>()).add(panel);
            }
        }
        for (Map.Entry<Long, List<Map<String, Object>>> entry : byRack.entrySet()) {
            Integer capacity = jdbcTemplate.queryForObject("select capacity_u from racks where id = ?", Integer.class, entry.getKey());
            List<Map<String, Object>> occupants = jdbcTemplate.queryForList("""
                select d.id as \"id\", d.start_u as \"startU\", coalesce(model.u_height, d.u_height) as \"uHeight\"
                from devices d left join device_models model on model.id = d.model_id
                where d.rack_id = ? and d.start_u is not null
                """, entry.getKey());
            Map<Integer, Long> occupiedBy = new HashMap<>();
            for (Map<String, Object> occupant : occupants) {
                Long occupantId = number(occupant.get("id"));
                int start = number(occupant.get("startU")).intValue();
                int height = panelIds.contains(occupantId) ? targetUHeight.intValue() : Math.max(1, nullableInt(occupant.get("uHeight"), 1));
                int end = start + height - 1;
                if (capacity == null || end > capacity) {
                    throw badRequest("更新后设备会超出机柜容量：U" + start + "-U" + end);
                }
                for (int unit = start; unit <= end; unit++) {
                    Long existing = occupiedBy.putIfAbsent(unit, occupantId);
                    if (existing != null && !existing.equals(occupantId)) {
                        throw badRequest("更新后机柜 U" + unit + " 会发生设备占位冲突");
                    }
                }
            }
        }
    }

    private boolean hasActivePortLink(Long deviceId) {
        Long count = jdbcTemplate.queryForObject("""
            select count(*) from ports p
            where p.device_id = ? and (
                exists(select 1 from planned_port_links link where link.status = 'ACTIVE' and (link.port_a_id = p.id or link.port_b_id = p.id))
            )
            """, Long.class, deviceId);
        return count != null && count > 0;
    }

    private Map<String, Object> newGroup(Map<String, Object> record, Map<String, Object> dtu) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("dtuControllerId", record.get("dtuControllerId") == null ? record.get("parentDtuControllerId") : record.get("dtuControllerId"));
        group.put("dtu", dtu);
        group.put("positionAbnormal", Boolean.TRUE.equals(record.get("positionAbnormal")));
        group.put("panels", new ArrayList<Map<String, Object>>());
        group.put("defaultPanelModelId", record.get("defaultPanelModelId"));
        group.put("defaultPanelModelCode", record.get("defaultPanelModelCode"));
        return group;
    }

    private void resolvePanelModelStatus(Map<String, Object> group) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> panels = (List<Map<String, Object>>) group.get("panels");
        panels.sort((left, right) -> Integer.compare(nullableInt(left.get("chainPosition"), Integer.MAX_VALUE), nullableInt(right.get("chainPosition"), Integer.MAX_VALUE)));
        List<Map<String, Object>> activePanels = panels.stream().filter(panel -> Boolean.TRUE.equals(panel.get("panelActive"))).toList();
        Set<Long> modelIds = new LinkedHashSet<>();
        for (Map<String, Object> panel : activePanels) {
            Long modelId = number(panel.get("modelId"));
            if (modelId != null) modelIds.add(modelId);
        }
        Long defaultModelId = number(group.get("defaultPanelModelId"));
        String consistency;
        if (activePanels.isEmpty()) consistency = "NO_ACTIVE_PANEL";
        else if (modelIds.isEmpty()) consistency = "PENDING_MODEL";
        else if (modelIds.size() > 1) consistency = "INCONSISTENT";
        else if (defaultModelId == null || !defaultModelId.equals(modelIds.iterator().next())) consistency = "UNCONFIGURED";
        else consistency = "CONSISTENT";
        group.put("panelModelStatus", consistency);
        group.put("activePanelCount", activePanels.size());
        group.put("inactivePanelCount", panels.size() - activePanels.size());
        group.put("effectivePanelModelId", modelIds.size() == 1 ? modelIds.iterator().next() : defaultModelId);
        group.put("effectivePanelModelCode", activePanels.stream().map(panel -> string(panel.get("modelCode"))).filter(this::hasText).distinct().count() == 1
            ? activePanels.stream().map(panel -> string(panel.get("modelCode"))).filter(this::hasText).findFirst().orElse(null)
            : group.get("defaultPanelModelCode"));
    }

    private Map<String, Object> summary(List<Map<String, Object>> records, List<Map<String, Object>> groups, List<Map<String, Object>> switches, List<Map<String, Object>> orphanPanels) {
        long dtuCount = records.stream().filter(row -> "DTU".equals(row.get("deviceType"))).count();
        long panelCount = records.stream().filter(row -> "ELECTRONIC_PATCH_PANEL".equals(row.get("deviceType"))).count();
        long pending = records.stream().filter(row -> !"READY".equals(row.get("profileStatus"))).count();
        long unplaced = records.stream().filter(row -> row.get("rackId") == null).count();
        long inconsistent = groups.stream().filter(group -> "INCONSISTENT".equals(group.get("panelModelStatus"))).count();
        return Map.of("dtus", dtuCount, "panels", panelCount,
            "passivePanels", records.stream().filter(row -> "PASSIVE_PATCH_PANEL".equals(row.get("deviceType"))).count(),
            "switches", switches.size(), "cableManagers", records.stream().filter(row -> "CABLE_MANAGER".equals(row.get("deviceType"))).count(), "pendingProfiles", pending,
            "unplaced", unplaced, "inconsistentGroups", inconsistent, "orphanPanels", orphanPanels.size());
    }

    private Map<String, Object> asset(Map<String, Object> row) {
        Map<String, Object> asset = new LinkedHashMap<>(row);
        asset.remove("positionAbnormal");
        String type = string(asset.get("deviceType"));
        String runtime = "DTU".equals(type) ? string(asset.get("dtuOnlineStatus"))
            : "ELECTRONIC_PATCH_PANEL".equals(type) ? string(asset.get("communication")) : null;
        asset.put("runtimeStatus", runtime);
        asset.put("locationLabel", locationLabel(asset));
        return asset;
    }

    private String locationLabel(Map<String, Object> asset) {
        if (asset.get("rackId") == null) return "未上架";
        List<String> parts = new ArrayList<>();
        addIfText(parts, string(asset.get("buildingName")));
        addIfText(parts, string(asset.get("floorName")));
        addIfText(parts, string(asset.get("roomName")));
        addIfText(parts, join(" / ", string(asset.get("rackCode")), string(asset.get("rackName"))));
        Long start = number(asset.get("startU"));
        Long height = number(asset.get("uHeight"));
        if (start != null) parts.add(height != null && height > 1 ? "U" + start + "-U" + (start + height - 1) : "U" + start);
        return String.join("｜", parts);
    }

    private void addIfText(Collection<String> values, String value) { if (hasText(value)) values.add(value); }
    private String join(String delimiter, String... values) { return java.util.Arrays.stream(values).filter(this::hasText).collect(java.util.stream.Collectors.joining(delimiter)); }
    private Long number(Object value) { return value instanceof Number number ? number.longValue() : value == null ? null : Long.valueOf(String.valueOf(value)); }
    private int nullableInt(Object value, int fallback) { Long number = number(value); return number == null ? fallback : number.intValue(); }
    private String string(Object value) { return value == null ? null : String.valueOf(value); }
    private boolean hasText(String value) { return value != null && !value.trim().isEmpty(); }
    private ResponseStatusException badRequest(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
