package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.AlertService;
import com.smartpatch.panel.phase2.CsvResponse;
import com.smartpatch.panel.nms.NmsAlertLifecycleService;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
public class AlertCenterController {

    private final JdbcTemplate jdbcTemplate;
    private final AlertService alertService;
    private final NmsAlertLifecycleService lifecycleService;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "false") boolean active
    ) {
        int safeCurrent = Math.max(current, 1);
        int requestedSize = limit == null ? size : limit;
        int safeSize = Math.min(Math.max(requestedSize, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        List<String> conditions = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (active) conditions.add(NmsAlertLifecycleService.ACTIVE_ALERT_FILTER);
        if (status != null && !status.isBlank()) {
            conditions.add("(status = ? or lifecycle_status = ?)");
            args.add(status);
            args.add(status);
        }
        String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        Long total = jdbcTemplate.queryForObject("select count(*) from alerts" + where, Long.class, args.toArray());
        args.add(safeSize);
        args.add(offset);
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from alerts" + where + " order by coalesce(last_seen_at, created_at) desc, id desc limit ? offset ?", args.toArray()),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    @PostMapping("/{id}/ack")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ack(@PathVariable Long id, Principal principal) {
        return alertService.transition(id, "acknowledged", "ACK", operator(principal), "告警已确认");
    }

    @PostMapping("/{id}/ignore")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ignore(@PathVariable Long id, Principal principal) {
        return alertService.transition(id, "ignored", "IGNORE", operator(principal), "告警已忽略");
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> resolve(@PathVariable Long id, Principal principal) {
        return alertService.transition(id, "resolved", "RESOLVE", operator(principal), "告警已处理");
    }

    @PostMapping("/{id}/process")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> process(@PathVariable Long id, Principal principal) {
        return lifecycleService.transition(id, "process", operator(principal), "告警处理中");
    }

    @PostMapping("/{id}/recover")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> recover(@PathVariable Long id, Principal principal) {
        return lifecycleService.transition(id, "recover", operator(principal), "告警已恢复");
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> close(@PathVariable Long id, Principal principal) {
        return lifecycleService.transition(id, "close", operator(principal), "告警已关闭");
    }

    @GetMapping("/{id}/detail")
    public Map<String, Object> detail(@PathVariable Long id) {
        return lifecycleService.detail(id);
    }

    @GetMapping("/{id}/actions")
    public Map<String, Object> actions(@PathVariable Long id) {
        return Map.of("records", lifecycleService.actions(id));
    }

    @GetMapping("/{id}/timeline")
    public Map<String, Object> timeline(@PathVariable Long id) {
        return Map.of("records", lifecycleService.timeline(id));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return Map.of(
            "unhandled", count("coalesce(lifecycle_status, 'ACTIVE') in ('ACTIVE', 'ACKED', 'PROCESSING')"),
            "acknowledged", count("coalesce(lifecycle_status, '') = 'ACKED'"),
            "critical", count("severity = 'critical' and coalesce(lifecycle_status, 'ACTIVE') not in ('IGNORED', 'RECOVERED', 'CLOSED')"),
            "total", count("1 = 1")
        );
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export() {
        StringBuilder csv = new StringBuilder("alert_no,alert_type,severity,title,status,last_seen_at\n");
        jdbcTemplate.queryForList("select alert_no, alert_type, severity, title, status, last_seen_at from alerts order by id desc")
            .forEach(row -> csv.append(row.get("alert_no")).append(",")
                .append(row.get("alert_type")).append(",")
                .append(row.get("severity")).append(",")
                .append(row.get("title")).append(",")
                .append(row.get("status")).append(",")
                .append(row.get("last_seen_at")).append("\n"));
        return CsvResponse.download("alerts-export.csv", csv.toString());
    }

    private Long count(String where) {
        return jdbcTemplate.queryForObject("select count(*) from alerts where " + where, Long.class);
    }

    private String operator(Principal principal) {
        return principal == null ? "system" : principal.getName();
    }
}
