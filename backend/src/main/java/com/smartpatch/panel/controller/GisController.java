package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.GisLayerService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gis")
@RequiredArgsConstructor
public class GisController {

    private final GisLayerService gisLayerService;

    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(required = false) Long campusId) {
        return gisLayerService.overview(campusId);
    }

    @GetMapping("/floors/{floorId}/overview")
    public Map<String, Object> floorOverview(@PathVariable Long floorId) {
        return gisLayerService.floorOverview(floorId);
    }
}
