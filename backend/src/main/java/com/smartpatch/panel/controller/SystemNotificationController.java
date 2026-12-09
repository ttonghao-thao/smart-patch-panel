package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.NotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemNotificationController {

    private final NotificationService service;
    private final JdbcTemplate jdbc;

    @PostMapping("/mail/{id}/test")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public Map<String, Object> test(@PathVariable long id, @Valid @RequestBody TestEmail request, Principal actor) {
        return service.sendTest(id, request.email(), actor.getName());
    }

    @GetMapping("/notifications")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> notifications(@RequestParam(defaultValue = "1") int current,
                                              @RequestParam(defaultValue = "10") int size,
                                              @RequestParam(defaultValue = "") String keyword,
                                              @RequestParam(defaultValue = "") String status,
                                              @RequestParam(required = false) LocalDate from,
                                              @RequestParam(required = false) LocalDate to) {
        String filter = " from notification_events where (? = '' or status = ?) "
            + "and (? = '' or concat_ws(' ', event_type, target_email, title) ilike ?) ";
        var args = new ArrayList<Object>(java.util.List.of(status, status, keyword, "%" + keyword + "%"));
        if (from != null) {
            filter += " and coalesce(sent_at, created_at) >= ?";
            args.add(from);
        }
        if (to != null) {
            filter += " and coalesce(sent_at, created_at) < ?";
            args.add(to.plusDays(1));
        }
        return page("select *", filter, args, current, size);
    }

    @GetMapping("/test-commands")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','OPERATOR')")
    public Map<String, Object> testCommands(@RequestParam(defaultValue = "1") int current,
                                             @RequestParam(defaultValue = "10") int size,
                                             @RequestParam(defaultValue = "") String keyword) {
        return page("select *", " from commands where control_test and concat_ws(' ', command_no, command_type, dtu_code, issued_by) ilike ?",
            new ArrayList<>(java.util.List.of("%" + keyword + "%")), current, size);
    }

    @GetMapping("/test-command-logs")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','OPERATOR')")
    public Map<String, Object> testCommandLogs(@RequestParam(defaultValue = "1") int current,
                                                @RequestParam(defaultValue = "10") int size,
                                                @RequestParam(defaultValue = "") String keyword) {
        return page("select command_logs.*", " from command_logs where exists (select 1 from commands c where c.id = command_logs.command_id and c.control_test) "
            + "and concat_ws(' ', status, message) ilike ?", new ArrayList<>(java.util.List.of("%" + keyword + "%")), current, size);
    }

    private Map<String, Object> page(String select, String filter, ArrayList<Object> args, int current, int size) {
        int page = Math.max(1, current);
        int limit = Math.min(200, Math.max(1, size));
        Long total = jdbc.queryForObject("select count(*)" + filter, Long.class, args.toArray());
        args.add(limit);
        args.add((page - 1L) * limit);
        return Map.of("records", jdbc.queryForList(select + filter + " order by id desc limit ? offset ?", args.toArray()),
            "total", total, "current", page, "size", limit);
    }

    public record TestEmail(@NotBlank @Email @Size(max = 255) String email) {}
}
