package com.smartpatch.panel.controller;

import com.smartpatch.panel.resource.GenericCrudService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsCorrelationService;
import com.smartpatch.panel.service.NmsTopologyService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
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
@RequestMapping("/api/relations")
@RequiredArgsConstructor
public class NmsRelationsPortalController {

    private final GenericCrudService crudService;
    private final NmsCorrelationService correlationService;
    private final NmsTopologyService topologyService;
    private final NmsCommandDispatchService commandDispatchService;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String status
    ) {
        if (status != null && !status.isBlank()) {
            return topologyService.relationStatus(current, size, keyword, status);
        }
        return crudService.page("port-relations", current, size, keyword);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return crudService.findById("port-relations", id);
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> payload) {
        return crudService.create("port-relations", payload);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return crudService.update("port-relations", id, payload);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        return crudService.delete("port-relations", id);
    }

    @PostMapping("/{id}/recalculate")
    public Map<String, Object> recalculate(@PathVariable Long id) {
        correlationService.evaluateRelation(id);
        return topology(id);
    }

    @PostMapping("/{id}/sync-to-dtu")
    public Map<String, Object> syncToDtu(@PathVariable Long id) {
        return commandDispatchService.syncRelationToDtu(id, "operator");
    }

    @GetMapping("/{id}/topology")
    public Map<String, Object> topology(@PathVariable Long id) {
        return jdbcTemplate.queryForMap("select * from nms_relation_status_view where id = ?", id);
    }

    @PostMapping("/recalculate")
    public Map<String, Object> recalculateAll() {
        return correlationService.evaluateAll();
    }

    @GetMapping("/topology")
    public Map<String, Object> topology(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "50") int size,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String status
    ) {
        return topologyService.relationStatus(current, size, keyword, status);
    }
}
