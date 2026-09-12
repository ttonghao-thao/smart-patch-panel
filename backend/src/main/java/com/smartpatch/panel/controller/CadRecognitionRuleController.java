package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CadRecognitionRuleService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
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

@RestController
@RequestMapping("/api/cad/recognition-rules")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class CadRecognitionRuleController {

    private final CadRecognitionRuleService service;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam Long buildingId) {
        return service.list(buildingId);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> create(@RequestBody Map<String, Object> payload, Principal principal) {
        return service.create(payload, operator(principal));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.update(id, payload, operator(principal));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> delete(@PathVariable Long id, Principal principal) {
        return service.delete(id, operator(principal));
    }

    private String operator(Principal principal) {
        return principal == null || principal.getName() == null ? "unknown" : principal.getName();
    }
}
