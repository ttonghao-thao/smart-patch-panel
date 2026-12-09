package com.smartpatch.panel.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartpatch.panel.service.DtuConfigTaskService;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
@RequestMapping("/api/dtu-config/tasks")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
@RequiredArgsConstructor
public class DtuConfigTaskController {

    private final DtuConfigTaskService tasks;

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> create(@RequestBody Map<String, Object> payload, Principal actor,
                                      @RequestHeader("Idempotency-Key") UUID key) {
        return tasks.create(payload, actor.getName(), key);
    }

    @GetMapping
    public Map<String, Object> history(@RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
                                       @RequestParam(required = false) String customer, @RequestParam(required = false) String version,
                                       @RequestParam(required = false) String scope, @RequestParam(required = false) String status,
                                       @RequestParam(required = false) String dtuCode, @RequestParam(required = false) LocalDate from,
                                       @RequestParam(required = false) LocalDate to) {
        return tasks.history(current, size, customer, version, scope, status, dtuCode, from, to);
    }

    @GetMapping("/legacy")
    public Map<String, Object> legacy(@RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size) {
        return tasks.legacy(current, size);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable long id) {
        return tasks.detail(id);
    }

    @GetMapping("/{id}/targets")
    public Map<String, Object> targets(@PathVariable long id, @RequestParam(required = false) String status,
                                       @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size) {
        return tasks.targets(id, status, current, size);
    }

    @GetMapping("/{id}/attempts")
    public Map<String, Object> attempts(@PathVariable long id, @RequestParam(required = false) Long target,
                                        @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size) {
        return tasks.attempts(id, target, current, size);
    }

    @PostMapping("/{id}/retry-preview")
    public Map<String, Object> retryPreview(@PathVariable long id, @RequestBody RetryPreview request) {
        return tasks.retryPreview(id, request.targets());
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JsonNode retry(@PathVariable long id, @RequestBody Retry request, Principal actor,
                          @RequestHeader("Idempotency-Key") UUID key) {
        return tasks.retry(id, request.attempts(), request.confirmForce(), key, actor.getName());
    }

    public record RetryPreview(List<Long> targets) {}
    public record Retry(Map<Long, Long> attempts, boolean confirmForce) {}
}
