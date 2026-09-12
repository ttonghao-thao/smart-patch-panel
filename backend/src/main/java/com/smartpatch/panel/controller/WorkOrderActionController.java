package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.WorkOrderActionService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class WorkOrderActionController {

    private final WorkOrderActionService service;

    @PostMapping("/api/alerts/{id}/to-work-order")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> alertToWorkOrder(@PathVariable Long id, Principal principal) {
        return service.fromAlert(id, operator(principal));
    }

    @PostMapping("/api/work-orders/{id}/assign")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> assign(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.assign(id, text(payload.get("assignee")), operator(principal));
    }

    @PostMapping("/api/work-orders/{id}/process")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> process(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.process(id, text(payload.get("message")), operator(principal));
    }

    @PostMapping("/api/work-orders/{id}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> close(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.close(id, text(payload.get("close_result")), operator(principal));
    }

    @GetMapping("/api/work-orders/{id}/logs")
    public Map<String, Object> logs(@PathVariable Long id) {
        return service.logs(id);
    }

    private String operator(Principal principal) {
        return principal == null ? "system" : principal.getName();
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
