package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.mapper.MapAssetMapper;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.model.entity.MapAsset;
import com.smartpatch.panel.service.StorageService;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/maps")
@RequiredArgsConstructor
public class MapController {

    private final MapAssetMapper mapAssetMapper;
    private final StorageService storageService;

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
        return mapAssetMapper.selectById(id);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MapAsset upload(@RequestParam Long floorId, @RequestPart("file") MultipartFile file) throws IOException {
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
}
