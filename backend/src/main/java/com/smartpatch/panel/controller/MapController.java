package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.mapper.MapAssetMapper;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.model.entity.MapAsset;
import com.smartpatch.panel.service.StorageService;
import com.smartpatch.panel.service.UploadValidationService;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/maps")
@RequiredArgsConstructor
public class MapController {

    private final MapAssetMapper mapAssetMapper;
    private final StorageService storageService;
    private final UploadValidationService uploadValidationService;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping
    public IPage<MapAsset> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "20") long size,
        @RequestParam(required = false) Long floorId
    ) {
        LambdaQueryWrapper<MapAsset> wrapper = new LambdaQueryWrapper<MapAsset>()
            .orderByDesc(MapAsset::getId);
        if (floorId != null) {
            wrapper.eq(MapAsset::getFloorId, floorId);
        }
        return mapAssetMapper.selectPage(new Page<>(current, size), wrapper);
    }

    @GetMapping("/{id}")
    public MapAsset findById(@PathVariable Long id) {
        MapAsset asset = mapAssetMapper.selectById(id);
        if (asset == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Map asset not found");
        }
        return asset;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public MapAsset upload(
        @RequestParam Long floorId,
        @RequestPart("file") MultipartFile file,
        @RequestParam(defaultValue = "false") boolean replace
    ) throws IOException {
        validateFloor(floorId);
        uploadValidationService.validateFloorPlan(file);
        if (replace) {
            cleanFloorPlanMarkers(floorId);
            jdbcTemplate.update("delete from map_assets where floor_id = ?", floorId);
        }
        StoredFile storedFile = storageService.store(file, "maps");

        MapAsset asset = new MapAsset();
        asset.setFloorId(floorId);
        asset.setFileName(storedFile.fileName());
        asset.setFileUrl(storedFile.url());
        asset.setContentType(storedFile.contentType());
        asset.setFileSize(storedFile.size());
        mapAssetMapper.insert(asset);
        return asset;
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, Object> delete(@PathVariable Long id) {
        MapAsset asset = findById(id);
        cleanFloorPlanBindings(asset.getFloorId());
        int deleted = mapAssetMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Map asset not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void cleanFloorPlanBindings(Long floorId) {
        if (floorId == null) {
            return;
        }
        jdbcTemplate.update("delete from info_points where floor_id = ?", floorId);
        jdbcTemplate.update("delete from rooms where floor_id = ?", floorId);
        jdbcTemplate.update("delete from floor_plan_markers where floor_id = ?", floorId);
    }

    private void cleanFloorPlanMarkers(Long floorId) {
        if (floorId == null) {
            return;
        }
        jdbcTemplate.update("delete from floor_plan_markers where floor_id = ?", floorId);
    }

    private void validateFloor(Long floorId) {
        if (floorId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择楼层");
        }
        Integer count = jdbcTemplate.queryForObject("select count(*) from floors where id = ?", Integer.class, floorId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层不存在，请刷新后重新选择");
        }
    }
}
