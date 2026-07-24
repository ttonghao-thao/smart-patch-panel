package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.model.entity.Building;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class BuildingControllerTest {

    @Test
    void createGeneratesBuildingCodeWhenOperatorOnlyInputsNameAndFloorCount() {
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setName("研发楼");
        building.setFloorCount(6);

        controller.create(building);

        assertNotNull(building.getCode());
        verify(buildingMapper).insert(building);
    }

    @Test
    void createRejectsMissingFloorCount() {
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setName("研发楼");

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(building));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(buildingMapper, never()).insert(building);
    }

    @Test
    void createRejectsDuplicateBuildingName() {
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setName("研发楼");
        building.setFloorCount(6);
        when(buildingMapper.selectCount(org.mockito.ArgumentMatchers.any(LambdaQueryWrapper.class))).thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(building));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(buildingMapper, never()).insert(building);
    }

    @Test
    void createRejectsBuildingNameWithLeadingOrTrailingSpaces() {
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setName(" 研发楼 ");
        building.setFloorCount(6);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(building));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(buildingMapper, never()).insert(building);
    }

    @Test
    void deleteCleansBuildingSpatialAndRackResourcesBeforeDeletingBuilding() {
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setId(8L);
        when(buildingMapper.selectById(8L)).thenReturn(building);
        when(buildingMapper.deleteById(8L)).thenReturn(1);

        controller.delete(8L);

        verify(jdbcTemplate).update(
            org.mockito.ArgumentMatchers.contains("delete from links"),
            org.mockito.ArgumentMatchers.eq(8L),
            org.mockito.ArgumentMatchers.eq(8L),
            org.mockito.ArgumentMatchers.eq(8L),
            org.mockito.ArgumentMatchers.eq(8L)
        );
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from ports"), org.mockito.ArgumentMatchers.eq(8L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from devices"), org.mockito.ArgumentMatchers.eq(8L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from racks"), org.mockito.ArgumentMatchers.eq(8L));
        verify(jdbcTemplate).update(
            org.mockito.ArgumentMatchers.contains("delete from info_points"),
            org.mockito.ArgumentMatchers.eq(8L),
            org.mockito.ArgumentMatchers.eq(8L)
        );
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from map_assets"), org.mockito.ArgumentMatchers.eq(8L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from rooms"), org.mockito.ArgumentMatchers.eq(8L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from floors"), org.mockito.ArgumentMatchers.eq(8L));
        verify(buildingMapper).deleteById(8L);
    }
}
