package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CadImportService;
import com.smartpatch.panel.service.CadImportWorker;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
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
@PreAuthorize("isAuthenticated()")
public class CadImportController {

    private final CadImportService service;
    private final CadImportWorker worker;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) Long buildingId) {
        return service.list(buildingId);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return service.detail(id);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> upload(
        @RequestParam Long buildingId,
        @RequestPart("file") MultipartFile file,
        Principal principal
    ) throws IOException {
        Map<String, Object> job = service.create(buildingId, file, operator(principal));
        worker.parseAsync(((Number) job.get("id")).longValue());
        return job;
    }

    @PostMapping("/{id}/parse")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> retry(@PathVariable Long id) {
        worker.parseAsync(id);
        return service.detail(id);
    }

    @PutMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> review(
        @PathVariable Long id,
        @RequestBody Map<String, Object> payload,
        Principal principal
    ) {
        return service.review(id, payload, operator(principal));
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> publish(@PathVariable Long id, Principal principal) {
        return service.publish(id, operator(principal));
    }

    private String operator(Principal principal) {
        return principal == null || principal.getName() == null ? "unknown" : principal.getName();
    }
}
