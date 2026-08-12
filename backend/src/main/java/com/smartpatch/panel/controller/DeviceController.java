package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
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
        entity.setDeviceType("SWITCH");
        entity.setSourceType("MANUAL");
        entity.setCustomerId(null);
        entity.setProfileStatus("READY");
        devicePlacementService.validate(entity, null);
        if (!"SWITCH".equals(entity.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备管理只能手动新增交换机型号");
        }
        Device created = super.create(entity);
        devicePortProvisioningService.provisionMissingPorts(created);
        switchSnmpBindingService.syncDevice(created.getId());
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
        String requiredDeviceType = "MQTT".equals(existing.getSourceType()) ? existing.getDeviceType() : "SWITCH";
        if ("MQTT".equals(existing.getSourceType())) {
            entity.setDeviceId(existing.getDeviceId());
            entity.setDeviceType(existing.getDeviceType());
            entity.setSourceType("MQTT");
            entity.setCustomerId(existing.getCustomerId());
            entity.setStatus(existing.getStatus());
            if ("ELECTRONIC_PATCH_PANEL".equals(existing.getDeviceType())
                && !java.util.Objects.equals(existing.getModelId(), entity.getModelId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "配线架型号必须通过所属 DTU 的批量型号操作统一修改");
            }
        } else {
            entity.setDeviceType("SWITCH");
            entity.setSourceType("MANUAL");
            entity.setCustomerId(null);
        }
        devicePlacementService.validate(entity, id);
        if (!requiredDeviceType.equals(entity.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备型号必须属于" + requiredDeviceType + "设备类型");
        }
        Device updated = super.update(id, entity);
        devicePortProvisioningService.provisionMissingPorts(updated);
        syncOperationalTables(updated);
        if ("SWITCH".equals(updated.getDeviceType())) {
            switchSnmpBindingService.syncDevice(updated.getId());
        }
        return updated;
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
        if (!"MANUAL".equals(existing.getSourceType()) || !"SWITCH".equals(existing.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "MQTT 同步的 DTU 和配线架不允许删除");
        }
        cleanDeviceResources(id);
        int deleted = deviceMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    @GetMapping("/available-for-rack")
    public Map<String, Object> availableForRack() {
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select d.*, dm.model_code, dm.device_category, dm.port_count,
                   dm.u_height as model_u_height, dm.panel_image_url,
                   brand.name as brand_name
            from devices d
            join device_models dm on dm.id = d.model_id
            left join device_brands brand on brand.id = dm.brand_id
            where d.rack_id is null
              and d.profile_status = 'READY'
              and dm.configuration_status = 'READY'
            order by d.device_type, d.device_id
            """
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

    private void cleanDeviceResources(Long deviceId) {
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
        jdbcTemplate.update(
            """
                delete from links
                where (source_type = 'PORT' and source_id in (select id from ports where device_id = ?))
                   or (target_type = 'PORT' and target_id in (select id from ports where device_id = ?))
                """,
            deviceId,
            deviceId
        );
        jdbcTemplate.update("delete from ports where device_id = ?", deviceId);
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
