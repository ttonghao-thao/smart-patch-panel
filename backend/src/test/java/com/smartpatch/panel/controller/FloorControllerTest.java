package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.model.entity.Floor;
import com.smartpatch.panel.model.entity.Building;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class FloorControllerTest {

    @Test
    void createRejectsMissingBuilding() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);

        Floor floor = new Floor();
        floor.setName("1F");
        floor.setFloorNo(1);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void createRejectsUnknownBuilding() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);

        Floor floor = new Floor();
        floor.setBuildingId(2L);
        floor.setName("1F");
        floor.setFloorNo(1);
        when(buildingMapper.selectById(2L)).thenReturn(null);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void createRejectsZeroFloorNo() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);

        Floor floor = new Floor();
        floor.setBuildingId(2L);
        floor.setName("0F");
        floor.setFloorNo(0);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void createRejectsDuplicateFloorNoInSameBuilding() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);

        Floor floor = new Floor();
        floor.setBuildingId(2L);
        floor.setName("一层");
        floor.setFloorNo(1);
        when(buildingMapper.selectById(2L)).thenReturn(new com.smartpatch.panel.model.entity.Building());
        when(floorMapper.selectCount(org.mockito.ArgumentMatchers.any(LambdaQueryWrapper.class))).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void createRejectsFloorNameWithLeadingOrTrailingSpaces() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);

        Floor floor = new Floor();
        floor.setBuildingId(2L);
        floor.setName(" 一层 ");
        floor.setFloorNo(1);
        when(buildingMapper.selectById(2L)).thenReturn(new com.smartpatch.panel.model.entity.Building());

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void createRejectsWhenBuildingFloorCapacityHasBeenReached() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        Building building = new Building();
        building.setId(2L);
        building.setFloorCount(1);
        when(buildingMapper.selectById(2L)).thenReturn(building);
        when(floorMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        Floor floor = new Floor();
        floor.setBuildingId(2L);
        floor.setName("二层");
        floor.setFloorNo(2);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(floor));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(floorMapper, never()).insert(floor);
    }

    @Test
    void updatePreservesBuildingAndFloorNoWhenRenamingFloor() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        Floor existing = new Floor();
        existing.setId(5L);
        existing.setBuildingId(2L);
        existing.setName("一层");
        existing.setFloorNo(1);
        Floor updated = new Floor();
        updated.setId(5L);
        updated.setBuildingId(2L);
        updated.setName("一层办公区");
        updated.setFloorNo(1);
        when(floorMapper.selectById(5L)).thenReturn(existing, updated);
        when(floorMapper.updateById(any(Floor.class))).thenReturn(1);

        Floor payload = new Floor();
        payload.setBuildingId(99L);
        payload.setName("一层办公区");
        payload.setFloorNo(9);

        controller.update(5L, payload);

        verify(floorMapper).updateById(org.mockito.ArgumentMatchers.<Floor>argThat(floor ->
            Long.valueOf(2L).equals(floor.getBuildingId())
                && Integer.valueOf(1).equals(floor.getFloorNo())
                && "一层办公区".equals(floor.getName())
        ));
    }

    @Test
    void deleteFloorCleansFloorResourcesBeforeDeletingFloor() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        Floor existing = new Floor();
        existing.setId(5L);
        when(floorMapper.selectById(5L)).thenReturn(existing);
        when(floorMapper.deleteById(5L)).thenReturn(1);

        controller.delete(5L);

        verify(jdbcTemplate).update(contains("delete from links"), eq(5L), eq(5L), eq(5L), eq(5L));
        verify(jdbcTemplate).update(contains("delete from ports"), eq(5L));
        verify(jdbcTemplate).update(contains("delete from devices"), eq(5L));
        verify(jdbcTemplate).update(contains("delete from racks"), eq(5L));
        verify(jdbcTemplate).update(contains("delete from info_points"), eq(5L), eq(5L));
        verify(jdbcTemplate).update(contains("delete from floor_plan_markers"), eq(5L));
        verify(jdbcTemplate).update(contains("delete from map_assets"), eq(5L));
        verify(jdbcTemplate).update(contains("delete from rooms"), eq(5L));
        verify(floorMapper).deleteById(5L);
    }

    @Test
    void markersCanBeCreatedListedAndDeletedForFloorPlan() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "办公室", "normalRoom", true, "wiringRoom", false)));
        when(jdbcTemplate.queryForMap(contains("insert into floor_plan_markers"), any(Object[].class)))
            .thenReturn(Map.of("id", 11L, "markerType", "INFO_POINT", "xPercent", 12.5, "yPercent", 66.0, "targetId", 9L));
        when(jdbcTemplate.queryForList(contains("from floor_plan_markers"), eq(1L)))
            .thenReturn(List.of(Map.of("id", 11L, "markerType", "INFO_POINT", "targetCode", "101", "targetName", "办公室")));
        when(jdbcTemplate.update(
            contains("delete from floor_plan_markers"),
            eq(11L),
            eq(1L)
        )).thenReturn(1);

        Map<String, Object> created = controller.createMarker(1L, Map.of(
            "markerType", "INFO_POINT",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        ));
        List<Map<String, Object>> markers = controller.markers(1L);
        Map<String, Object> deleted = controller.deleteMarker(1L, 11L);

        assertEquals(11L, created.get("id"));
        assertEquals("101", created.get("targetCode"));
        assertEquals("INFO_POINT", markers.get(0).get("markerType"));
        assertEquals(true, deleted.get("deleted"));
    }

    @Test
    void updateMarkerPersistsDraggedRoomCoordinates() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.update(contains("update floor_plan_markers"), eq(12.5), eq(66.0), eq(11L), eq(1L))).thenReturn(1);

        Map<String, Object> result = controller.updateMarkerPosition(1L, 11L, Map.of(
            "xPercent", 12.5,
            "yPercent", 66.0
        ));

        assertEquals(12.5, result.get("xPercent"));
        assertEquals(66.0, result.get("yPercent"));
        verify(jdbcTemplate).update(contains("update floor_plan_markers"), eq(12.5), eq(66.0), eq(11L), eq(1L));
    }

    @Test
    void createMarkerRejectsMissingRoomTarget() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createMarker(1L, Map.of(
            "markerType", "INFO_POINT",
            "xPercent", 12.5,
            "yPercent", 66.0
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(jdbcTemplate, never()).queryForMap(contains("insert into floor_plan_markers"), any(Object[].class));
    }

    @Test
    void createMarkerRejectsRoomMarkerWhenRoomTypeDoesNotMatch() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "办公室", "normalRoom", true, "wiringRoom", false)));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createMarker(1L, Map.of(
            "markerType", "WIRING_ROOM",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(jdbcTemplate, never()).queryForMap(contains("insert into floor_plan_markers"), any(Object[].class));
    }

    @Test
    void createMarkerRejectsDuplicateNormalOrWiringRoomMarker() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "办公室", "normalRoom", true, "wiringRoom", true)));
        when(jdbcTemplate.queryForObject(contains("from floor_plan_markers"), eq(Long.class), eq(1L), eq(9L)))
            .thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createMarker(1L, Map.of(
            "markerType", "NORMAL_ROOM",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(jdbcTemplate, never()).queryForMap(contains("insert into floor_plan_markers"), any(Object[].class));
    }

    @Test
    void createMarkerAllowsMultipleInfoPointsInSameNormalRoom() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "办公室", "normalRoom", true, "wiringRoom", false)));
        when(jdbcTemplate.queryForMap(contains("insert into floor_plan_markers"), any(Object[].class)))
            .thenReturn(Map.of("id", 12L, "markerType", "INFO_POINT", "targetId", 9L));

        Map<String, Object> created = controller.createMarker(1L, Map.of(
            "markerType", "INFO_POINT",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        ));

        assertEquals(12L, created.get("id"));
        verify(jdbcTemplate).queryForMap(contains("insert into floor_plan_markers"), any(Object[].class));
    }

    @Test
    void createMarkerAllowsInfoPointInWiringRoom() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "配线间101", "normalRoom", false, "wiringRoom", true)));
        when(jdbcTemplate.queryForMap(contains("insert into floor_plan_markers"), any(Object[].class)))
            .thenReturn(Map.of("id", 13L, "markerType", "INFO_POINT", "targetId", 9L));

        Map<String, Object> created = controller.createMarker(1L, Map.of(
            "markerType", "INFO_POINT",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        ));

        assertEquals(13L, created.get("id"));
    }

    @Test
    void createMarkerRejectsWhenFloorPlanHasNotBeenUploaded() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(1L))).thenReturn(0L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createMarker(1L, Map.of(
            "markerType", "INFO_POINT",
            "targetType", "ROOM",
            "targetId", 9L,
            "xPercent", 12.5,
            "yPercent", 66.0
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertTrue(exception.getReason().contains("请先上传楼层户型图"));
        verify(jdbcTemplate, never()).queryForMap(contains("insert into floor_plan_markers"), any(Object[].class));
    }

    @Test
    void infoPointDetailReturnsFirstInfoPointProfileForFloorRoom() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(floorMapper.selectById(1L)).thenReturn(new Floor());
        when(jdbcTemplate.queryForList(contains("from rooms"), eq(9L), eq(1L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "101", "name", "办公室", "normalRoom", true, "wiringRoom", false)));
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(1L), eq(9L)))
            .thenReturn(List.of(Map.of(
                "id", 21L,
                "name", "信息点 001",
                "department", "研发部",
                "personName", "小陈",
                "macAddress", "00:11:22:33:44:55",
                "ipAddress", "192.168.1.20",
                "phone", "8001"
            )));

        Map<String, Object> detail = controller.infoPointDetail(1L, 9L);

        assertEquals("信息点 001", detail.get("name"));
        assertEquals("研发部", detail.get("department"));
        assertEquals("小陈", detail.get("personName"));
        assertEquals("192.168.1.20", detail.get("ipAddress"));
    }

    @Test
    void optionsExposeBuildingCodeForFloorIdentity() {
        FloorMapper floorMapper = mock(FloorMapper.class);
        BuildingMapper buildingMapper = mock(BuildingMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        FloorController controller = new FloorController(floorMapper, buildingMapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(org.mockito.ArgumentMatchers.anyString())).thenReturn(List.of(
            Map.of("id", 1L, "buildingCode", "B001", "name", "一层", "floorNo", 1)
        ));

        Map<String, Object> response = controller.options();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) response.get("records");
        assertEquals("B001", records.get(0).get("buildingCode"));
    }
}
