package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DeviceControllerTest {

    @Test
    void deleteDeviceCleansPortsAndRackLinksBeforeDeletingDevice() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        DevicePlacementService placementService = mock(DevicePlacementService.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceController controller = new DeviceController(deviceMapper, placementService, provisioningService, jdbcTemplate);
        Device existing = new Device();
        existing.setId(7L);
        when(deviceMapper.selectById(7L)).thenReturn(existing);
        when(deviceMapper.deleteById(7L)).thenReturn(1);

        controller.delete(7L);

        verify(jdbcTemplate).update(contains("delete from planned_port_links"), eq(7L), eq(7L));
        verify(jdbcTemplate).update(contains("delete from actual_port_links"), eq(7L), eq(7L));
        verify(jdbcTemplate).update(contains("delete from links"), eq(7L), eq(7L));
        verify(jdbcTemplate).update(contains("delete from ports"), eq(7L));
        verify(deviceMapper).deleteById(7L);
    }
}
