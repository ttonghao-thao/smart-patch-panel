package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.service.CascadeMonitor;
import com.smartpatch.panel.service.DeviceManagementService;
import com.smartpatch.panel.service.SwitchSnmpBindingService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.smartpatch.panel.rack.RackConflictException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DeviceController extends BaseCrudController<Device> {

    private final DeviceMapper deviceMapper;
    private final DevicePlacementService devicePlacementService;
    private final DevicePortProvisioningService devicePortProvisioningService;
    private final DeviceManagementService deviceManagementService;
    private final SwitchSnmpBindingService switchSnmpBindingService;
    private final JdbcTemplate jdbcTemplate;
    private final CascadeMonitor cascadeMonitor;
    private final com.smartpatch.panel.rack.RackEventPublisher rackEvents;

    @Override
    protected BaseMapper<Device> getMapper() {
        return deviceMapper;
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Device create(@Valid @RequestBody Device entity) {
        if (entity.getDeviceType() == null) entity.setDeviceType("SWITCH");
        entity.setSourceType("MANUAL");
        entity.setCustomerId(null);
        entity.setProfileStatus("READY");
        devicePlacementService.validate(entity, null);
        if (java.util.Set.of("DTU", "ELECTRONIC_PATCH_PANEL").contains(entity.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DTU 和电子配线架须通过 MQTT 注册");
        }
        Device created = super.create(entity);
        devicePortProvisioningService.provisionMissingPorts(created);
        if ("SWITCH".equals(created.getDeviceType())) {
            switchSnmpBindingService.syncDevice(created.getId());
        }
        return created;
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Device update(@PathVariable Long id, @Valid @RequestBody Device entity) {
        Device existing = deviceMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        // Generic PUT preserves omitted placement. Explicit unmount uses /rack-placement.
        if (entity.getRackId() == null && entity.getStartU() == null) {
            entity.setRackId(existing.getRackId());
            entity.setStartU(existing.getStartU());
        }
        String requiredDeviceType = existing.getDeviceType();
        if ("MQTT".equals(existing.getSourceType())) {
            entity.setDeviceId(existing.getDeviceId());
            entity.setDeviceType(existing.getDeviceType());
            entity.setSourceType("MQTT");
            entity.setCustomerId(existing.getCustomerId());
            entity.setStatus(existing.getStatus());
            if ("ELECTRONIC_PATCH_PANEL".equals(existing.getDeviceType())
                && !java.util.Objects.equals(existing.getModelId(), entity.getModelId())) {
                throw new RackConflictException("配线架型号必须通过所属 DTU 的批量型号操作统一修改");
            }
            if ("ELECTRONIC_PATCH_PANEL".equals(existing.getDeviceType())
                && existing.getRackId() == null
                && entity.getRackId() != null
                && entity.getDtuControllerId() == null
                && !hasActivePatchPanelController(existing, id)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "配线架上架时必须选择控制 DTU");
            }
        } else {
            entity.setDeviceType(existing.getDeviceType());
            entity.setSourceType("MANUAL");
            entity.setCustomerId(null);
        }
        verifyPanelOwner(entity, id);
        devicePlacementService.validate(entity, id);
        if (!requiredDeviceType.equals(entity.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备型号必须属于" + requiredDeviceType + "设备类型");
        }
        var affected = checkPlacement(id, existing.getRackId(), entity.getRackId());
        if (!java.util.Objects.equals(existing.getModelId(), entity.getModelId())) {
            checkRouteReferences(id, false);
        }
        Device updated = super.update(id, entity);
        refreshPlacement(id, existing.getRackId(), updated.getRackId(), affected);
        devicePortProvisioningService.provisionMissingPorts(updated);
        syncOperationalTables(updated);
        if ("SWITCH".equals(updated.getDeviceType())) {
            switchSnmpBindingService.syncDevice(updated.getId());
        }
        return updated;
    }

    @PutMapping("/{id}/rack-placement")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Device updateRackPlacement(@PathVariable Long id, @RequestBody RackPlacementRequest request) {
        Device existing = deviceMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        Long previousRackId = existing.getRackId();
        existing.setRackId(request.rackId());
        existing.setStartU(request.startU());
        existing.setDtuControllerId(request.dtuControllerId());
        if (existing.getRackId() != null && existing.getStartU() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所属机柜和起始 U 必须同时填写或同时留空");
        }
        if (existing.getRackId() == null && existing.getStartU() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所属机柜和起始 U 必须同时填写或同时留空");
        }
        if (existing.getRackId() != null
            && "ELECTRONIC_PATCH_PANEL".equals(existing.getDeviceType())
            && existing.getDtuControllerId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "配线架上架时必须选择控制 DTU");
        }
        var affected = checkPlacement(id, previousRackId, request.rackId());
        if (previousRackId != null && request.rackId() == null) {
            jdbcTemplate.update(
                """
                    delete from planned_port_links
                    where rack_id = ?
                      and (port_a_id in (select id from ports where device_id = ?)
                           or port_b_id in (select id from ports where device_id = ?))
                    """,
                previousRackId,
                id,
                id
            );
        }
        verifyPanelOwner(existing, id);
        devicePlacementService.validate(existing, id);
        jdbcTemplate.update(
            "update devices set rack_id = ?, start_u = ?, updated_at = now() where id = ?",
            existing.getRackId(),
            existing.getStartU(),
            id
        );
        refreshPlacement(id, previousRackId, request.rackId(), affected);
        syncOperationalTables(existing);
        return deviceMapper.selectById(id);
    }

    public record RackPlacementRequest(Long rackId, Integer startU, Long dtuControllerId) {
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        Device existing = deviceMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        if (!"MANUAL".equals(existing.getSourceType()) || java.util.Set.of("DTU", "ELECTRONIC_PATCH_PANEL").contains(existing.getDeviceType())) {
            throw new RackConflictException("MQTT 同步的 DTU 和配线架不允许删除");
        }
        checkRouteReferences(id, false);
        cleanDeviceResources(id);
        int deleted = deviceMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    @DeleteMapping("/{id}/offline")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> deleteOffline(@PathVariable Long id) {
        Device asset = deviceMapper.selectById(id);
        if (asset == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备已不存在");
        boolean cascade = "DTU".equals(asset.getDeviceType());
        if (!"MQTT".equals(asset.getSourceType()) || !(cascade || "ELECTRONIC_PATCH_PANEL".equals(asset.getDeviceType()))) {
            throw new RackConflictException("仅支持删除离线 MQTT 设备");
        }

        // Serialize with REGISTER and presence updates before checking the latest panel samples.
        var owners = jdbcTemplate.queryForList("""
            select id from dtu_controllers where not archived and
            """ + (cascade ? "device_id = ? and online_status = 'OFFLINE'"
                : "id in (select dtu_id from panel_asset_ownership where device_id = ?)") + " for update",
            Long.class, id);
        if (owners.size() != 1) throw new RackConflictException("DTU 未离线或归属已变化");
        Long owner = owners.get(0);
        jdbcTemplate.queryForList("select id from dtu_panels where dtu_id = ? order by id for update", owner);
        var panels = jdbcTemplate.queryForList("""
            select a.id, p.panel_id, p.communication, p.address, p.active, a.source_type
            from panel_asset_ownership p join devices a on a.id=p.device_id
            where p.dtu_id=? and (? or a.id=?) order by a.id for update of a
            """, owner, cascade, id);
        if (!cascade && (panels.size() != 1 || !"OFFLINE".equals(panels.get(0).get("communication")))) {
            throw new RackConflictException("配线架未确认离线或归属已变化");
        }
        if (cascade && Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select 1 from dtu_panels p where p.dtu_id=? and p.device_id is not null
                and not exists (select 1 from panel_asset_ownership o where o.device_id=p.device_id))
            """, Boolean.class, owner))) {
            throw new RackConflictException("存在归属不明确的配线架，请先核对关系");
        }
        if (cascade) {
            var configured = jdbcTemplate.queryForList("""
                select r.path,m.manual_enabled,m.is_default from dtu_rack_relations m
                join rack_location r using(rack_id) where m.dtu_id=?
                """, owner);
            if (!configured.isEmpty()) throw new RackConflictException(
                "请先解除人工关联及默认管理域：" + configured);
        }
        for (var panel : panels) {
            if (!"MQTT".equals(panel.get("source_type"))) {
                throw new RackConflictException("配线架资产来源异常");
            }
            Long panelDevice = (Long) panel.get("id");
            cleanDeviceResources(panelDevice);
            jdbcTemplate.update("delete from dtu_port_states where dtu_id=? and panel_id=?", owner, panel.get("panel_id"));
            jdbcTemplate.update("delete from nms_dtu_rs485_nodes where dtu_id=? and panel_id=?", owner, panel.get("panel_id"));
            jdbcTemplate.update("delete from nms_patch_panels where device_id=?", panelDevice);
            jdbcTemplate.update("delete from dtu_panels where device_id=?", panelDevice);
            deleteAsset(panelDevice);
            if (!cascade && Boolean.TRUE.equals(panel.get("active"))) {
                // Keep the device-reported count intact. A new registration or panel STATUS supersedes removal.
                if (panel.get("address")!=null) jdbcTemplate.update("""
                    update dtu_controllers set removed_panel_addresses=array_append(removed_panel_addresses,?::integer)
                    where id=? and not (?::integer=any(removed_panel_addresses))
                    """,panel.get("address"),owner,panel.get("address"));
                cascadeMonitor.afterPanelDeletion(owner);
            }
        }
        if (cascade) {
            cleanDeviceResources(id);
            jdbcTemplate.update("delete from dtu_controllers where id=?", owner);
            deleteAsset(id);
        }
        return Map.of("deleted", true, "id", id, "deletedPanels", panels.size());
    }

    private void deleteAsset(Long id) {
        if (deviceMapper.deleteById(id) != 1) {
            throw new RackConflictException("资产已变化，请刷新后重试");
        }
    }

    @GetMapping("/available-for-rack")
    public Map<String, Object> availableForRack() {
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select d.*, dm.model_code, dm.device_category, dm.port_count,
                   dm.u_height as model_u_height, dm.panel_image_url,
                   brand.name as brand_name,
                   (select panel.dtu_id from dtu_panels panel
                    where panel.device_id = d.id and panel.active = true
                    order by panel.last_seen_at desc nulls last, panel.id limit 1) as dtu_controller_id,
                   (select controller.code from dtu_panels panel
                    join dtu_controllers controller on controller.id = panel.dtu_id
                    where panel.device_id = d.id and panel.active = true
                    order by panel.last_seen_at desc nulls last, panel.id limit 1) as dtu_code
            from devices d
            join device_models dm on dm.id = d.model_id
            join device_types dtype on dtype.code = dm.device_category and dtype.supports_rack
            left join device_brands brand on brand.id = dm.brand_id
            where d.rack_id is null
              and d.profile_status = 'READY'
              and dm.configuration_status = 'READY'
            order by d.device_type, d.device_id
            """
        ));
    }

    @GetMapping("/dtu-options-for-rack")
    public Map<String, Object> dtuOptionsForRack(@org.springframework.web.bind.annotation.RequestParam Long rackId) {
        return Map.of("records", jdbcTemplate.queryForList(
            """
                select controller.id,
                       controller.code as dtu_id,
                       device.id as device_id,
                       device.device_id as device_code,
                       device.rack_id as rack_id,
                       (device.rack_id = ?) as same_rack
                from dtu_controllers controller
                join devices device on device.id = controller.device_id
                where controller.archived = false
                  and device.device_type = 'DTU'
                  and device.source_type = 'MQTT'
                order by (device.rack_id = ?) desc nulls last, controller.code
                """,
            rackId,
            rackId
        ));
    }

    @GetMapping("/management-overview")
    public Map<String, Object> managementOverview(
        @org.springframework.web.bind.annotation.RequestParam(required = false) String keyword,
        @org.springframework.web.bind.annotation.RequestParam(required = false) String customerId,
        @org.springframework.web.bind.annotation.RequestParam(required = false) Long rackId,
        @org.springframework.web.bind.annotation.RequestParam(required = false) String profileStatus,
        @org.springframework.web.bind.annotation.RequestParam(required = false) String online
    ) {
        return deviceManagementService.overview(keyword, customerId, rackId, profileStatus, online);
    }

    @PutMapping("/dtu-groups/{dtuDeviceId}/panel-model")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> setDtuPanelModel(
        @PathVariable Long dtuDeviceId,
        @RequestBody Map<String, Object> payload
    ) {
        Object rawModelId = payload.get("modelId");
        if (!(rawModelId instanceof Number number)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择配线架设备型号");
        }
        return deviceManagementService.setPanelModel(dtuDeviceId, number.longValue());
    }

    private void checkRouteReferences(Long id, boolean moving) {
        jdbcTemplate.queryForList("select id from devices where id=? for update", id);
        var links = jdbcTemplate.queryForList("""
            select id from planned_port_links where status='ACTIVE' and route_device_id is not null
              and (route_device_id=? or (? and port_a_id in (select id from ports where device_id=?)))
            """, Long.class, id, moving, id);
        if (!links.isEmpty()) throw new RackConflictException("请先编辑直连链路并移除途经设备，链路 ID " + links);
    }

    private java.util.Set<Long> checkPlacement(Long id, Long previous, Long target) {
        var affected = new java.util.HashSet<Long>();
        if (previous != null) affected.add(previous);
        if (target != null) affected.add(target);
        if (java.util.Objects.equals(previous,target)) return affected;
        checkRouteReferences(id, true);
        var blocked = jdbcTemplate.queryForList("""
            select l.id from planned_port_links l
            join rack_location origin on origin.rack_id=l.rack_id
            left join rack_location dest on dest.rack_id=?
            where l.status='ACTIVE' and exists(select from ports where device_id=? and id in (l.port_a_id,l.port_b_id))
              and (case when ?::bigint is null then port_rack(l.port_b_id)<>l.rack_id
                else dest.status is distinct from 'ACTIVE' or dest.building_id is distinct from origin.building_id
                  or (select count(distinct customer_id) from rack_customers
                      where rack_id in (l.rack_id,port_rack(l.port_b_id),dest.rack_id))>1 end)
            """,Long.class,target,id,target);
        if (!blocked.isEmpty()) throw new RackConflictException("请先处理受影响规划链路 ID " + blocked);
        var relations = jdbcTemplate.queryForList("""
            select m.rack_id from dtu_controllers c join dtu_rack_relations m on m.dtu_id=c.id
            join rack_location r on r.rack_id=m.rack_id left join rack_location dest on dest.rack_id=?
            where c.device_id=? and (dest.rack_id is null or dest.building_id is distinct from r.building_id)
            """, Long.class,target,id);
        if (!relations.isEmpty()) throw new RackConflictException("请先处理 DTU 管理范围，机柜 ID " + relations);
        affected.addAll(jdbcTemplate.queryForList("""
            select distinct d.rack_id from planned_port_links l join ports p on p.id in (l.port_a_id,l.port_b_id)
            join devices d on d.id=p.device_id where l.status='ACTIVE' and d.rack_id is not null
            and exists(select from ports where device_id=? and id in (l.port_a_id,l.port_b_id))
            """,Long.class,id));
        return affected;
    }

    private void refreshPlacement(Long id, Long previous, Long target, java.util.Set<Long> affected) {
        if (!java.util.Objects.equals(previous,target)) {
            if (target!=null) {
                jdbcTemplate.update("""
                    with moved as (
                        update planned_port_links l set rack_id=port_rack(l.port_a_id),version=version+1,updated_at=now(),
                            wiring_confirmed_by=null,wiring_confirmed_at=null
                        where exists(select from ports where device_id=? and id in (l.port_a_id,l.port_b_id))
                          and status='ACTIVE' returning id,rack_id
                    ) update planned_link_verifications v set rack_id=m.rack_id from moved m where v.planned_link_id=m.id
                    """,id);
            }
            jdbcTemplate.update("update nms_switches set rack_id=? where device_id=?",target,id);
            if (previous!=null) jdbcTemplate.update("""
                delete from dtu_rack_relations m where rack_id=? and not manual_enabled
                and not exists(select from dtu_rack_scope s where s.rack_id=m.rack_id and s.dtu_id=m.dtu_id)
                """,previous);
        }
        for (var rack : affected) rackEvents.publishAfterCommit(rack,"RACK_STATUS_SNAPSHOT",Map.of("rackId",rack));
    }

    private void cleanDeviceResources(Long deviceId) {
        var current = jdbcTemplate.queryForList("select rack_id from devices where id=? for update",Long.class,deviceId);
        if (!current.isEmpty()) {
            var affected = checkPlacement(deviceId, current.get(0), null);
            for (var rack : affected) {
                rackEvents.publishAfterCommit(rack, "RACK_STATUS_SNAPSHOT", Map.of("rackId",rack));
            }
        }
        jdbcTemplate.update(
            """
                delete from static_links
                where id in (
                    select distinct node.static_link_id
                    from static_link_nodes node
                    where node.node_type in ('SWITCH_PORT', 'PATCH_PANEL_PORT', 'IDF_PATCH_PORT', 'SWITCH_PATCH_PORT')
                      and node.ref_id in (select id from ports where device_id = ?)
                )
                """,
            deviceId
        );
        jdbcTemplate.update(
            """
                delete from planned_port_links
                where port_a_id in (select id from ports where device_id = ?)
                   or port_b_id in (select id from ports where device_id = ?)
                """,
            deviceId,
            deviceId
        );
        jdbcTemplate.update("delete from ports where device_id = ?", deviceId);
    }

    private void verifyPanelOwner(Device panel, Long id) {
        if ("ELECTRONIC_PATCH_PANEL".equals(panel.getDeviceType()) && panel.getDtuControllerId() != null
            && !hasActivePatchPanelController(panel, id)) {
            throw new RackConflictException(
                "控制 DTU 与注册归属不一致，请由目标 DTU 重新注册并选择新资产");
        }
    }

    private boolean hasActivePatchPanelController(Device panel, Long id) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            """
                select exists (
                    select 1
                    from dtu_panels panel
                    join dtu_controllers controller on controller.id = panel.dtu_id
                    join devices dtu_device on dtu_device.id = controller.device_id
                    where panel.device_id = ?
                      and panel.active = true
                      and controller.id = coalesce(?::bigint, controller.id)
                      and controller.archived = false
                      and controller.customer_id = coalesce(?, controller.customer_id)
                      and dtu_device.device_type = 'DTU'
                      and dtu_device.source_type = 'MQTT'
                )
                """,
            Boolean.class,
            id,
            panel.getDtuControllerId(),
            panel.getCustomerId()
        ));
    }

    private void syncOperationalTables(Device device) {
        if ("DTU".equals(device.getDeviceType())) {
            jdbcTemplate.update(
                "update dtu_controllers set ip_address = ?, rack_id = ?, u_position = ?, updated_at = now() where device_id = ?",
                device.getIpAddress(), device.getRackId(), device.getStartU(), device.getId()
            );
        } else if ("ELECTRONIC_PATCH_PANEL".equals(device.getDeviceType())) {
            jdbcTemplate.update(
                """
                update nms_patch_panels
                set model_id = ?, port_count = (select port_count from device_models where id = ?),
                    rack_id = ?, u_position = ?, updated_at = now()
                where device_id = ?
                """,
                device.getModelId(), device.getModelId(), device.getRackId(), device.getStartU(), device.getId()
            );
        }
    }
}
