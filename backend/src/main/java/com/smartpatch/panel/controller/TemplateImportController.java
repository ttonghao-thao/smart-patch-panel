package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.TemplateExcelImportService;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class TemplateImportController {

    private final TemplateExcelImportService templateExcelImportService;

    @PostMapping("/rack/static-links/import/validate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> validateStaticLinks(@RequestParam("file") MultipartFile file) throws IOException {
        return templateExcelImportService.validateStaticLinks(file);
    }

    @GetMapping("/rack/planned-links/export")
    public ResponseEntity<byte[]> exportPlans() throws IOException {
        return xlsx("rack-plans.xlsx",templateExcelImportService.exportRackPlans());
    }

    @GetMapping("/rack/static-links/import/template")
    public ResponseEntity<byte[]> staticLinkTemplate() throws IOException {
        return xlsx("static-links-template.xlsx", templateExcelImportService.staticLinkTemplate());
    }

    @PostMapping("/rack/static-links/import/commit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> commitStaticLinks(@RequestBody Map<String, Object> payload) {
        return templateExcelImportService.commitStaticLinks(payload);
    }

    @PostMapping("/information-points/import/validate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> validateInfoPoints(@RequestParam("file") MultipartFile file) throws IOException {
        return templateExcelImportService.validateInfoPoints(file);
    }

    @GetMapping("/information-points/import/template")
    public ResponseEntity<byte[]> infoPointTemplate() throws IOException {
        return xlsx("info-points-template.xlsx", templateExcelImportService.infoPointTemplate());
    }

    @PostMapping("/information-points/import/commit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> commitInfoPoints(@RequestBody Map<String, Object> payload) {
        return templateExcelImportService.commitInfoPoints(payload);
    }

    private ResponseEntity<byte[]> xlsx(String filename, byte[] content) {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(content);
    }
}
