package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.rack.RackVisualizationService;
import com.smartpatch.panel.mapper.InfoPointMapper;
import com.smartpatch.panel.service.StorageService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WebPortalCompatibilityControllerTest {

    @Test
    void compatibilityAndCanonicalInfoPointControllersHaveNoAmbiguousMappings() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WebPortalCompatibilityController compatibilityController = new WebPortalCompatibilityController(
            jdbcTemplate,
            mock(StorageService.class),
            mock(RackVisualizationService.class),
            mock(QrBatchController.class)
        );
        InfoPointController infoPointController = new InfoPointController(mock(InfoPointMapper.class), jdbcTemplate);

        assertDoesNotThrow(() -> MockMvcBuilders
            .standaloneSetup(compatibilityController, infoPointController)
            .build());
    }

    @Test
    void exposesFloorsUnderBuildingForWebPortalFlow() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WebPortalCompatibilityController controller = new WebPortalCompatibilityController(
            jdbcTemplate,
            mock(StorageService.class),
            mock(RackVisualizationService.class),
            mock(QrBatchController.class)
        );
        when(jdbcTemplate.queryForList(contains("from floors"), eq(2L))).thenReturn(List.of(
            Map.of("id", 9L, "name", "一层", "building_id", 2L)
        ));

        Map<String, Object> response = controller.buildingFloors(2L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) response.get("records");
        assertEquals(9L, records.get(0).get("id"));
    }

    @Test
    void exposesCabinetsUnderWiringRoomForWebPortalFlow() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WebPortalCompatibilityController controller = new WebPortalCompatibilityController(
            jdbcTemplate,
            mock(StorageService.class),
            mock(RackVisualizationService.class),
            mock(QrBatchController.class)
        );
        when(jdbcTemplate.queryForList(contains("from racks"), eq(5L))).thenReturn(List.of(
            Map.of("id", 3L, "code", "RACK-01", "room_id", 5L)
        ));

        Map<String, Object> response = controller.cabinetsByWiringRoom(5L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) response.get("records");
        assertEquals("RACK-01", records.get(0).get("code"));
    }
}
