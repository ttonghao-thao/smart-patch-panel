package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.GisLayerService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gis")
@RequiredArgsConstructor
public class GisLayerController {

    private final GisLayerService gisLayerService;

    @GetMapping("/layers")
    public List<Map<String, Object>> layers(
        @RequestParam(required = false) Long campusId,
        @RequestParam(required = false) Long floorId
    ) {
        return gisLayerService.listLayers(campusId, floorId);
    }

    @PostMapping("/layers")
    public Map<String, Object> createLayer(@RequestBody Map<String, Object> payload) {
        return gisLayerService.createLayer(payload);
    }

    @PutMapping("/layers/{id}")
    public Map<String, Object> updateLayer(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return gisLayerService.updateLayer(id, payload);
    }

    @DeleteMapping("/layers/{id}")
    public Map<String, Object> deleteLayer(@PathVariable Long id) {
        return gisLayerService.deleteLayer(id);
    }

    @GetMapping("/layers/{id}/features")
    public Map<String, Object> layerFeatures(@PathVariable Long id) {
        return gisLayerService.layerFeatures(id);
    }

    @PostMapping("/layers/{id}/features")
    public Map<String, Object> createFeature(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return gisLayerService.createFeature(id, payload);
    }

    @PutMapping("/features/{id}")
    public Map<String, Object> updateFeature(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return gisLayerService.updateFeature(id, payload);
    }

    @DeleteMapping("/features/{id}")
    public Map<String, Object> deleteFeature(@PathVariable Long id) {
        return gisLayerService.deleteFeature(id);
    }
}
