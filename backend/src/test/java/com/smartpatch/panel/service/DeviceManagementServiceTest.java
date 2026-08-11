package com.smartpatch.panel.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DeviceManagementServiceTest {

    @Test
    void overviewUsesTheFinalSchemaFloorNumberInsteadOfANonexistentFloorCode() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceManagementService service = new DeviceManagementService(jdbcTemplate, mock(DevicePortProvisioningService.class));
        when(jdbcTemplate.queryForList(contains("from devices d"), eq("%device%"))).thenReturn(List.of());

        service.overview("device", null, null, null, null);

        verify(jdbcTemplate).queryForList(contains("floor.floor_no as \"floorNo\""), eq("%device%"));
    }

    @Test
    void appliesOnePanelModelToEveryActivePanelAndRecordsTheDtuDefault() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceManagementService service = new DeviceManagementService(jdbcTemplate, provisioningService);
        when(jdbcTemplate.queryForList(contains("from device_models"), eq(9L))).thenReturn(List.of(Map.of(
            "id", 9L, "modelCode", "PANEL-24P", "deviceCategory", "ELECTRONIC_PATCH_PANEL", "uHeight", 1L, "portCount", 24L
        )));
        when(jdbcTemplate.queryForList(contains("from dtu_controllers controller"), eq(71L))).thenReturn(List.of(Map.of(
            "controllerId", 8L, "dtuId", "DTU-001", "customerId", "CUST-001"
        )));
        when(jdbcTemplate.queryForList(contains("from dtu_panels panel"), eq(8L))).thenReturn(List.of(
            Map.of("id", 101L, "modelId", 4L, "portCount", 24L),
            Map.of("id", 102L, "modelId", 4L, "portCount", 24L)
        ));

        Map<String, Object> result = service.setPanelModel(71L, 9L);

        verify(jdbcTemplate).update(contains("default_panel_model_id"), eq(9L), eq(8L));
        verify(jdbcTemplate).update(contains("profile_status = 'READY'"), eq(9L), eq("PANEL-24P"), eq(1L), eq(101L));
        verify(jdbcTemplate).update(contains("profile_status = 'READY'"), eq(9L), eq("PANEL-24P"), eq(1L), eq(102L));
        verify(provisioningService, times(2)).provisionMissingPorts(any());
        org.assertj.core.api.Assertions.assertThat(result).containsEntry("affectedCount", 2).containsEntry("modelCode", "PANEL-24P");
    }
}
