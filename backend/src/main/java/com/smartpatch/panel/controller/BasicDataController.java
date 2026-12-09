package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.BasicDataService;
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
@RequestMapping("/api/system/{type:device-types|port-types|info-point-types|room-types}")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class BasicDataController {

    private final BasicDataService service;

    @GetMapping
    public Map<String, Object> page(@PathVariable String type, @RequestParam(defaultValue = "1") int current,
                                    @RequestParam(defaultValue = "10") int size, @RequestParam(required = false) String keyword) {
        return service.page(type, current, size, keyword);
    }

    @GetMapping("/options")
    public List<Map<String, Object>> options(@PathVariable String type) {
        return service.options(type);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> create(@PathVariable String type, @RequestBody Map<String, Object> payload) {
        return service.create(type, payload);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> update(@PathVariable String type, @PathVariable long id, @RequestBody Map<String, Object> payload) {
        return service.update(type, id, payload);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> delete(@PathVariable String type, @PathVariable long id) {
        return service.delete(type, id);
    }
}
