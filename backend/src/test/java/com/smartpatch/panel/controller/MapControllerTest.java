package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.MapAssetMapper;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.model.entity.MapAsset;
import com.smartpatch.panel.service.StorageService;
import com.smartpatch.panel.service.UploadValidationService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

class MapControllerTest {

    @Test
    void deleteFloorPlanPreservesRoomsInfoPointsAndMarkersOnSameFloor() {
        MapAssetMapper mapAssetMapper = mock(MapAssetMapper.class);
        StorageService storageService = mock(StorageService.class);
        UploadValidationService uploadValidationService = mock(UploadValidationService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MapController controller = new MapController(mapAssetMapper, storageService, uploadValidationService, jdbcTemplate, mock(com.smartpatch.panel.service.CadImportService.class));
        MapAsset asset = new MapAsset();
        asset.setId(7L);
        asset.setFloorId(3L);
        when(mapAssetMapper.selectById(7L)).thenReturn(asset);
        when(mapAssetMapper.deleteById(7L)).thenReturn(1);

        Map<String, Object> result = controller.delete(7L);

        assertEquals(true, result.get("deleted"));
        verify(jdbcTemplate, never()).update("delete from info_points where floor_id = ?", 3L);
        verify(jdbcTemplate, never()).update("delete from rooms where floor_id = ?", 3L);
        verify(jdbcTemplate, never()).update("delete from floor_plan_markers where floor_id = ?", 3L);
    }

    @Test
    void uploadFloorPlanPreservesExistingMarkersBeforeSavingNewPlan() throws Exception {
        MapAssetMapper mapAssetMapper = mock(MapAssetMapper.class);
        StorageService storageService = mock(StorageService.class);
        UploadValidationService uploadValidationService = mock(UploadValidationService.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MapController controller = new MapController(mapAssetMapper, storageService, uploadValidationService, jdbcTemplate, mock(com.smartpatch.panel.service.CadImportService.class));
        MockMultipartFile file = new MockMultipartFile("file", "floor.png", "image/png", "x".getBytes());
        when(jdbcTemplate.queryForObject("select count(*) from floors where id = ?", Integer.class, 3L)).thenReturn(1);
        when(storageService.store(file, "maps")).thenReturn(new StoredFile("floor.png", "/uploads/maps/floor.png", "image/png", 1));
        when(mapAssetMapper.insert(any(MapAsset.class))).thenAnswer(invocation -> {
            invocation.<MapAsset>getArgument(0).setId(17L);
            return 1;
        });

        controller.upload(3L, file, true);

        verify(jdbcTemplate, never()).update("delete from info_points where floor_id = ?", 3L);
        verify(jdbcTemplate, never()).update("delete from rooms where floor_id = ?", 3L);
        verify(jdbcTemplate, never()).update("delete from floor_plan_markers where floor_id = ?", 3L);
        verify(jdbcTemplate).update(contains("delete from map_assets"), eq(3L));
        verify(jdbcTemplate).update(contains("x_percent = coalesce"), eq(17L), eq(3L));
        verify(mapAssetMapper).insert(any(MapAsset.class));
    }
}
