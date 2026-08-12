package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.service.DeviceManagementService;
import com.smartpatch.panel.service.SwitchSnmpBindingService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class DeviceControllerTest {

    @Test
    void deleteDeviceCleansPortsAndRackLinksBeforeDeletingDevice() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        DevicePlacementService placementService = mock(DevicePlacementService.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceController controller = new DeviceController(deviceMapper, placementService, provisioningService, mock(DeviceManagementService.class), mock(SwitchSnmpBindingService.class), jdbcTemplate);
        Device existing = new Device();
        existing.setId(7L);
        existing.setSourceType("MANUAL");
        existing.setDeviceType("SWITCH");
        when(deviceMapper.selectById(7L)).thenReturn(existing);
        when(deviceMapper.deleteById(7L)).thenReturn(1);

        controller.delete(7L);

        verify(jdbcTemplate).update(contains("delete from planned_port_links"), eq(7L), eq(7L));
        verify(jdbcTemplate).update(contains("delete from links"), eq(7L), eq(7L));
        verify(jdbcTemplate).update(contains("delete from ports"), eq(7L));
        verify(deviceMapper).deleteById(7L);
    }

    @Test
    void rejectsDeletingMqttManagedDevice() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        Device mqttDevice = new Device();
        mqttDevice.setId(8L);
        mqttDevice.setSourceType("MQTT");
        mqttDevice.setDeviceType("DTU");
        when(deviceMapper.selectById(8L)).thenReturn(mqttDevice);
        DeviceController controller = new DeviceController(
            deviceMapper,
            mock(DevicePlacementService.class),
            mock(DevicePortProvisioningService.class),
            mock(DeviceManagementService.class),
            mock(SwitchSnmpBindingService.class),
            mock(JdbcTemplate.class)
        );

        assertThatThrownBy(() -> controller.delete(8L))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("不允许删除");
    }
}
