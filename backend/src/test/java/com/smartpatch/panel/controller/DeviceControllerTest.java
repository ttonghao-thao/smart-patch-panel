package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.isNull;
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
    void createsAndDeletesManualCableManagerWithoutSnmpBinding() {
        DeviceMapper mapper = mock(DeviceMapper.class);
        DevicePlacementService placement = mock(DevicePlacementService.class);
        SwitchSnmpBindingService snmp = mock(SwitchSnmpBindingService.class);
        DeviceController controller = new DeviceController(mapper, placement, mock(DevicePortProvisioningService.class),
            mock(DeviceManagementService.class), snmp, mock(JdbcTemplate.class));
        Device cable = new Device();
        cable.setId(7L);
        cable.setDeviceId("CABLE-01");
        cable.setDeviceType("CABLE_MANAGER");
        controller.create(cable);
        org.assertj.core.api.Assertions.assertThat(cable.getSourceType()).isEqualTo("MANUAL");
        verify(mapper).insert(cable);
        org.mockito.Mockito.verifyNoInteractions(snmp);
        when(mapper.selectById(7L)).thenReturn(cable);
        when(mapper.deleteById(7L)).thenReturn(1);
        controller.delete(7L);
        verify(mapper).deleteById(7L);
    }

    @Test
    void manualCableManagerWritesRetainAdministratorPermission() throws Exception {
        for (String method : java.util.List.of("create", "update", "delete", "updateRackPlacement")) {
            java.lang.reflect.Method handler = java.util.Arrays.stream(DeviceController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(method) && !candidate.isBridge()).findFirst().orElseThrow();
            org.assertj.core.api.Assertions.assertThat(handler.getAnnotation(
                org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        }
    }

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

    @Test
    void unmountsDeviceWithoutDeletingItsAssetOrPorts() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        DevicePlacementService placementService = mock(DevicePlacementService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        Device existing = new Device();
        existing.setId(9L);
        existing.setSourceType("MQTT");
        existing.setDeviceType("DTU");
        existing.setRackId(3L);
        existing.setStartU(41);
        when(deviceMapper.selectById(9L)).thenReturn(existing);
        DeviceController controller = new DeviceController(
            deviceMapper,
            placementService,
            mock(DevicePortProvisioningService.class),
            mock(DeviceManagementService.class),
            mock(SwitchSnmpBindingService.class),
            jdbcTemplate
        );

        controller.updateRackPlacement(9L, new DeviceController.RackPlacementRequest(null, null, null));

        verify(placementService).validate(existing, 9L);
        verify(jdbcTemplate).update(contains("delete from planned_port_links"), eq(3L), eq(9L), eq(9L));
        verify(jdbcTemplate).update(contains("update devices set rack_id"), isNull(), isNull(), eq(9L));
        verify(jdbcTemplate).update(contains("update dtu_controllers"), isNull(), isNull(), isNull(), eq(9L));
        verify(deviceMapper, org.mockito.Mockito.never()).deleteById(9L);
    }

    @Test
    void requiresControllerWhenMountingAnUnplacedPatchPanel() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        Device existing = new Device();
        existing.setId(10L);
        existing.setSourceType("MQTT");
        existing.setDeviceType("ELECTRONIC_PATCH_PANEL");
        existing.setModelId(2L);
        when(deviceMapper.selectById(10L)).thenReturn(existing);
        Device entity = new Device();
        entity.setModelId(2L);
        entity.setRackId(3L);
        entity.setStartU(31);
        DeviceController controller = new DeviceController(
            deviceMapper,
            mock(DevicePlacementService.class),
            mock(DevicePortProvisioningService.class),
            mock(DeviceManagementService.class),
            mock(SwitchSnmpBindingService.class),
            mock(JdbcTemplate.class)
        );

        assertThatThrownBy(() -> controller.update(10L, entity))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("必须选择控制 DTU");
    }
}
