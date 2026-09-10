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
        startParse(((Number) job.get("id")).longValue());
        return job;
    }

    @PostMapping("/{id}/parse")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> retry(@PathVariable Long id) {
        startParse(id);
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

    @PostMapping("/{id}/assistance")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> assistance(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return service.assistance(id, payload);
    }

    @PostMapping("/{id}/floor-capacity")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> adjustFloorCapacity(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.adjustFloorCapacity(id, payload, operator(principal));
    }

    @PostMapping("/{id}/candidates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> addCandidate(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.addCandidate(id, payload, operator(principal));
    }

    @PostMapping("/{id}/registration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> registerSheet(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.registerSheet(id, payload, operator(principal));
    }

    @PostMapping("/{id}/regions")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> regions(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        String token = service.prepareRegions(id, payload, operator(principal));
        dispatch(id, token);
        return service.detail(id);
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> publish(@PathVariable Long id, @RequestParam Long reviewVersion, Principal principal) {
        return service.publish(id, reviewVersion, operator(principal));
    }

    private void startParse(Long id) {
        String token = service.markParsing(id);
        dispatch(id, token);
    }

    private void dispatch(Long id, String token) {
        try { worker.parseAsync(id, token); }
        catch (org.springframework.core.task.TaskRejectedException error) {
            service.markFailed(id, token, "解析队列已满，请稍后重试");
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "解析队列已满，请稍后重试");
        }
    }

    private String operator(Principal principal) {
        return principal == null || principal.getName() == null ? "unknown" : principal.getName();
    }
}
