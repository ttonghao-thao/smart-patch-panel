package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.RackMapper;
import com.smartpatch.panel.model.entity.Rack;
import com.smartpatch.panel.rack.RackVisualizationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class RackControllerTest {

    @Test
    void deleteRackCleansDevicesPortsAndLinksBeforeDeletingRack() {
        RackMapper rackMapper = mock(RackMapper.class);
        RackVisualizationService visualizationService = mock(RackVisualizationService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RackController controller = new RackController(rackMapper, visualizationService, jdbcTemplate);
        Rack rack = new Rack();
        rack.setId(3L);
        when(rackMapper.selectById(3L)).thenReturn(rack);
        when(rackMapper.deleteById(3L)).thenReturn(1);

        controller.delete(3L);

        verify(jdbcTemplate).update(contains("delete from planned_port_links"), eq(3L));
        verify(jdbcTemplate).update(contains("delete from actual_port_links"), eq(3L));
        verify(jdbcTemplate).update(contains("delete from links"), eq(3L), eq(3L));
        verify(jdbcTemplate).update(contains("delete from ports"), eq(3L));
        verify(jdbcTemplate).update(contains("delete from devices"), eq(3L));
        verify(rackMapper).deleteById(3L);
    }

    @Test
    void createRejectsRackOutsideWiringRoom() {
        RackMapper rackMapper = mock(RackMapper.class);
        RackVisualizationService visualizationService = mock(RackVisualizationService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RackController controller = new RackController(rackMapper, visualizationService, jdbcTemplate);
        Rack rack = new Rack();
        rack.setRoomId(8L);
        rack.setCode("R-01");
        rack.setName("普通房间机柜");
        rack.setCapacityU(42);
        when(jdbcTemplate.queryForObject(contains("from rooms"), eq(Long.class), eq(8L))).thenReturn(0L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(rack));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void createRejectsCapacityOutsideSupportedRange() {
        RackMapper rackMapper = mock(RackMapper.class);
        RackVisualizationService visualizationService = mock(RackVisualizationService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RackController controller = new RackController(rackMapper, visualizationService, jdbcTemplate);
        Rack rack = new Rack();
        rack.setRoomId(8L);
        rack.setCode("R-01");
        rack.setName("配线间机柜");
        rack.setCapacityU(61);
        when(jdbcTemplate.queryForObject(contains("from rooms"), eq(Long.class), eq(8L))).thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(rack));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }
}
