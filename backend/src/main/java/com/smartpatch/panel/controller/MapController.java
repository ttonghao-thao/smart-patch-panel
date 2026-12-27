package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.mapper.MapAssetMapper;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.model.entity.MapAsset;
import com.smartpatch.panel.service.StorageService;
import com.smartpatch.panel.service.UploadValidationService;
import com.smartpatch.panel.service.CadImportService;
import java.io.IOException;
import java.security.Principal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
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
@PreAuthorize("isAuthenticated()")
public class MapController {

    private final MapAssetMapper mapAssetMapper;
    private final StorageService storageService;
    private final UploadValidationService uploadValidationService;
    private final JdbcTemplate jdbcTemplate;
    private final CadImportService imports;

    @GetMapping("/{id}/calibration")
    public Map<String, Object> calibration(@PathVariable long id) {
        return imports.mapScale(id);
    }

    @PutMapping("/{id}/calibration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> calibrate(@PathVariable long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return imports.calibrateMap(id, payload, principal.getName());
    }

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
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public MapAsset upload(
        @RequestParam Long floorId,
        @RequestPart("file") MultipartFile file,
        @RequestParam(defaultValue = "false") boolean replace
    ) throws IOException {
        validateFloor(floorId);
        uploadValidationService.validateFloorPlan(file);
        if (replace) {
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
        if (asset.getId() != null) {
            jdbcTemplate.update(
                """
                update info_points
                set map_asset_id = ?,
                    x_percent = coalesce(x_percent, 8 + mod(id * 37, 84)),
                    y_percent = coalesce(y_percent, 8 + mod(id * 53, 84)),
                    updated_at = now()
                where floor_id = ?
                  and (map_asset_id is null or x_percent is null or y_percent is null)
                """,
                asset.getId(), floorId
            );
        }
        return asset;
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> delete(@PathVariable Long id) {
        MapAsset asset = findById(id);
        int deleted = mapAssetMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Map asset not found");
        }
        return Map.of("deleted", true, "id", id);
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
