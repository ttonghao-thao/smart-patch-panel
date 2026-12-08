package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.DeviceModelManagementService;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/device-model-management")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DeviceModelManagementController {

    private final DeviceModelManagementService service;

    @GetMapping("/models")
    public Map<String, Object> catalog() {
        return service.catalog();
    }

    @PostMapping("/models")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> createDraft(@RequestBody Map<String, Object> payload) {
        return service.createDraft(payload);
    }

    @PutMapping("/models/{id}/configuration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> saveConfiguration(
        @PathVariable Long id,
        @RequestBody Map<String, Object> payload
    ) {
        return service.saveConfiguration(id, payload);
    }

    @PutMapping("/models/{id}/panel-configuration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> savePanelConfiguration(
        @PathVariable Long id,
        @RequestBody Map<String, Object> payload
    ) {
        return service.savePanelConfiguration(id, payload);
    }

    @PutMapping(value = "/models/{id}/rear-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> replaceRearImage(
        @PathVariable Long id,
        @RequestParam int expectedVersion,
        @RequestParam MultipartFile file
    ) throws IOException {
        return service.replaceRearImage(id, expectedVersion, file);
    }

    @DeleteMapping("/models/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        return service.delete(id);
    }
}
