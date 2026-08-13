package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsMacMonitoringService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/nms-mac")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsMacMonitorController {

    private final NmsMacMonitoringService macMonitoringService;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return macMonitoringService.dashboard();
    }

    @PostMapping("/analyze")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> analyze(Principal principal) {
        return macMonitoringService.analyzeRecentSnapshots(principal == null ? "system" : principal.getName());
    }

    @GetMapping("/timeline")
    public Map<String, Object> timeline(
        @RequestParam(required = false) String mac,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return macMonitoringService.timeline(mac, limit);
    }

    @GetMapping("/policies")
    public Map<String, Object> policies(@RequestParam(defaultValue = "100") int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select p.*, r.relation_code, sp.if_name, sw.switch_name
                from nms_mac_policies p
                left join nms_port_relations r on r.id = p.relation_id
                left join nms_switch_ports sp on sp.id = p.switch_port_id
                left join nms_switches sw on sw.id = sp.switch_id
                order by p.id desc
                limit ?
                """,
                safeLimit
            )
        );
    }
}
