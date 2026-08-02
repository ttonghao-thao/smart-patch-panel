package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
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
        devicePlacementService.validate(entity, null);
        Device created = super.create(entity);
        devicePortProvisioningService.provisionMissingPorts(created);
        return created;
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Device update(@PathVariable Long id, @Valid @RequestBody Device entity) {
        devicePlacementService.validate(entity, id);
        Device updated = super.update(id, entity);
        devicePortProvisioningService.provisionMissingPorts(updated);
        return updated;
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (deviceMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        cleanDeviceResources(id);
        int deleted = deviceMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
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
                delete from actual_port_links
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
}
