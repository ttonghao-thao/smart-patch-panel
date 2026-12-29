package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.service.CascadeMonitor;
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
            mock(DeviceManagementService.class), snmp, mock(JdbcTemplate.class), mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class));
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
        DeviceController controller = new DeviceController(deviceMapper, placementService, provisioningService, mock(DeviceManagementService.class), mock(SwitchSnmpBindingService.class), jdbcTemplate, mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class));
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
            mock(JdbcTemplate.class), mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class)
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
            jdbcTemplate, mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class)
        );

        controller.updateRackPlacement(9L, new DeviceController.RackPlacementRequest(null, null, null));

        verify(placementService).validate(existing, 9L);
        verify(jdbcTemplate).update(contains("delete from planned_port_links"), eq(3L), eq(9L), eq(9L));
        verify(jdbcTemplate).update(contains("update devices set rack_id"), isNull(), isNull(), eq(9L));
        verify(jdbcTemplate).update(contains("update dtu_controllers"), isNull(), isNull(), isNull(), eq(9L));
        verify(deviceMapper, org.mockito.Mockito.never()).deleteById(9L);
    }

    @Test
    void mountsAnUnplacedPatchPanelUsingItsActiveController() {
        DeviceMapper mapper = mock(DeviceMapper.class);
        DevicePlacementService placement = mock(DevicePlacementService.class);
        DevicePortProvisioningService ports = mock(DevicePortProvisioningService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DeviceController controller = new DeviceController(
            mapper, placement, ports, mock(DeviceManagementService.class), mock(SwitchSnmpBindingService.class), jdbc, mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class)
        );
        Device existing = new Device();
        existing.setId(10L);
        existing.setDeviceType("ELECTRONIC_PATCH_PANEL");
        existing.setDeviceId("PANEL_test_3");
        existing.setSourceType("MQTT");
        existing.setCustomerId("test-customer");
        existing.setModelId(2L);
        Device entity = new Device();
        entity.setModelId(2L);
        entity.setRackId(3L);
        entity.setStartU(16);
        when(mapper.selectById(10L)).thenReturn(existing, entity);
        when(mapper.updateById(entity)).thenReturn(1);
        when(jdbc.queryForObject(contains("from dtu_panels"), eq(Boolean.class), eq(10L), eq(null), eq("test-customer")))
            .thenReturn(true);

        assertThat(controller.update(10L, entity)).isSameAs(entity);

        verify(placement).validate(entity, 10L);
        verify(ports).provisionMissingPorts(entity);
        verify(jdbc).queryForObject(contains("from dtu_panels"), eq(Boolean.class), eq(10L), eq(null), eq("test-customer"));
        verify(jdbc).update(contains("update nms_patch_panels"), eq(2L), eq(2L), eq(3L), eq(16), eq(10L));
        verify(jdbc).update(contains("update planned_port_links l set rack_id=port_rack(l.port_a_id)"),eq(10L));
        verify(jdbc).update(contains("update nms_switches set rack_id"),eq(3L),eq(10L));
        verify(jdbc).queryForList(contains("select id from devices"),eq(10L));
        verify(jdbc).queryForList(contains("route_device_id=?"),eq(Long.class),eq(10L),eq(true),eq(10L));
        verify(jdbc).queryForList(contains("select distinct d.rack_id"),eq(Long.class),eq(10L));
        verify(jdbc).queryForList(contains("from dtu_controllers c join dtu_rack_relations"),eq(Long.class),eq(3L),eq(10L));
        verify(jdbc).queryForList(contains("select l.id"),eq(Long.class),eq(3L),eq(10L),eq(3L));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void requiresControllerWhenMountingAnUnplacedPatchPanelWithoutAnActiveRelation() {
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        DevicePlacementService placement = mock(DevicePlacementService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Device existing = new Device();
        existing.setId(10L);
        existing.setSourceType("MQTT");
        existing.setDeviceType("ELECTRONIC_PATCH_PANEL");
        existing.setCustomerId("test-customer");
        existing.setModelId(2L);
        when(deviceMapper.selectById(10L)).thenReturn(existing);
        when(jdbc.queryForObject(contains("from dtu_panels"), eq(Boolean.class), eq(10L), eq(null), eq("test-customer")))
            .thenReturn(false);
        Device entity = new Device();
        entity.setModelId(2L);
        entity.setRackId(3L);
        entity.setStartU(31);
        DeviceController controller = new DeviceController(
            deviceMapper,
            placement,
            mock(DevicePortProvisioningService.class),
            mock(DeviceManagementService.class),
            mock(SwitchSnmpBindingService.class),
            jdbc, mock(CascadeMonitor.class), mock(com.smartpatch.panel.rack.RackEventPublisher.class)
        );

        assertThatThrownBy(() -> controller.update(10L, entity))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("必须选择控制 DTU");
        verifyNoInteractions(placement);
    }
}
