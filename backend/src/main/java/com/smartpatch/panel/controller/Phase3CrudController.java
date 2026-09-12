package com.smartpatch.panel.controller;

import com.smartpatch.panel.resource.GenericCrudService;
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
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/phase3")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class Phase3CrudController {

    private final GenericCrudService crudService;

    @GetMapping("/{resource}")
    public Map<String, Object> page(
        @PathVariable String resource,
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "10") int size,
        @RequestParam(required = false) String keyword
    ) {
        return crudService.page("phase3", resource, current, size, keyword);
    }

    @GetMapping("/{resource}/{id}")
    public Map<String, Object> findById(@PathVariable String resource, @PathVariable Long id) {
        return crudService.findById("phase3", resource, id);
    }

    @PostMapping("/{resource}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> create(@PathVariable String resource, @RequestBody Map<String, Object> payload) {
        return crudService.create("phase3", resource, payload);
    }

    @PutMapping("/{resource}/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> update(@PathVariable String resource, @PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return crudService.update("phase3", resource, id, payload);
    }

    @DeleteMapping("/{resource}/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> delete(@PathVariable String resource, @PathVariable Long id) {
        return crudService.delete("phase3", resource, id);
    }
}
