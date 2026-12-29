package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class CableManagerModelTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final DevicePortProvisioningService provisioning = mock(DevicePortProvisioningService.class);
    private final DeviceModelManagementService service = new DeviceModelManagementService(jdbc, provisioning, null);

    private Map<String, Object> payload(int height) {
        Map<String, Object> values = new LinkedHashMap<>(Map.of(
            "expectedVersion", 0, "brand_id", 3L, "model_code", "CABLE-TEST",
            "device_category", "CABLE_MANAGER", "u_height", height,
            "panel_image_url", height == 1 ? "/device-panels/default-cable-1u-front.png" : "/uploads/device-panels/cable-test-rack-front.png",
            "ports", List.of()));
        when(jdbc.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(new LinkedHashMap<>(values)));
        when(jdbc.queryForObject("select count(*) from device_brands where id = ?", Long.class, 3L)).thenReturn(1L);
        return values;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void completesZeroPortModelFromSampleWithoutProvisioning(int height) {
        Map<String, Object> values = payload(height);
        when(jdbc.update(contains("update device_models"), eq(3L), eq("CABLE-TEST"), eq("CABLE_MANAGER"),
            eq(values.get("panel_image_url")), eq(0), eq(height), eq("CABLE_MANAGER"), eq(1000), eq(height * 120),
            eq(""), eq((String) null), eq(7L), eq(0))).thenReturn(1);
        when(jdbc.queryForList(contains("where model.id = ?"), eq(7L)))
            .thenReturn(List.of(Map.of("configuration_status", "READY", "port_count", 0)));

        assertThat(service.saveConfiguration(7L, values)).containsEntry("configuration_status", "READY").containsEntry("port_count", 0);
        verifyNoInteractions(provisioning);
        verify(jdbc, never()).update(contains("insert into device_model_ports"), any(Object[].class));
    }

    @Test
    void rejectsPortPayloadBeforeAnyWrite() {
        Map<String, Object> values = payload(1);
        values.put("ports", List.of(Map.of("port_name", "P1")));
        assertThatThrownBy(() -> service.saveConfiguration(7L, values))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("理线架不允许配置端口");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void twoUnitModelCannotUseOneUnitBuiltInSample() {
        Map<String, Object> values = payload(2);
        values.put("panel_image_url", "/device-panels/default-cable-1u-front.png");
        assertThatThrownBy(() -> service.saveConfiguration(7L, values))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("默认样张与设备类型或高度不匹配");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void operatorCannotTurnCableManagerIntoPortBearingDevice() {
        Map<String, Object> values = payload(1);
        values.put("device_category", "SWITCH");
        values.put("ports", List.of(Map.of("port_name", "P1")));
        assertThatThrownBy(() -> service.savePanelConfiguration(7L, values))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("理线架不允许配置端口");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
