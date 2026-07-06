package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CadImportService;
import java.io.IOException;
import java.nio.file.Path;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/cad/imports")
@RequiredArgsConstructor
public class CadImportController {

    private final CadImportService cadImportService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(
        @RequestPart("file") MultipartFile file,
        @RequestParam String targetType,
        @RequestParam Long targetId,
        Principal principal
    ) throws IOException {
        return cadImportService.upload(file, targetType, targetId, principal == null ? "system" : principal.getName());
    }

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "10") int size,
        @RequestParam(required = false) String keyword
    ) {
        return cadImportService.page(current, size, keyword);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return cadImportService.findById(id);
    }

    @PostMapping("/{id}/parse")
    public Map<String, Object> parse(@PathVariable Long id) {
        return cadImportService.parse(id);
    }

    @PutMapping("/{id}/layers")
    public Map<String, Object> updateLayers(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return cadImportService.updateLayers(id, payload);
    }

    @PutMapping("/{id}/calibration")
    public Map<String, Object> updateCalibration(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return cadImportService.updateCalibration(id, payload);
    }

    @PostMapping("/{id}/convert")
    public Map<String, Object> convert(@PathVariable Long id) {
        return cadImportService.convert(id);
    }

    @GetMapping("/{id}/failures")
    public Map<String, Object> failures(@PathVariable Long id) {
        return Map.of("records", cadImportService.failures(id));
    }

    @GetMapping("/{id}/artifacts/{type}")
    public ResponseEntity<Resource> artifact(@PathVariable Long id, @PathVariable String type) throws IOException {
        Path path = cadImportService.artifactPath(id, type);
        Resource resource = new UrlResource(path.toUri());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + path.getFileName() + "\"")
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(resource);
    }
}
