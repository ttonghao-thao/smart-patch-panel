package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.util.Map;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsPatchPanelPortalController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsCommandDispatchService commandDispatchService;

    @GetMapping("/api/patch-panels/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return jdbcTemplate.queryForMap("select * from nms_patch_panels where id = ?", id);
    }

    @GetMapping("/api/patch-panels/{id}/ports")
    public Map<String, Object> ports(@PathVariable Long id) {
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from nms_patch_panel_ports where patch_panel_id = ? order by port_no", id)
        );
    }

    @PostMapping("/api/patch-panels/{id}/ports/{portId}/led")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> setLed(
        @PathVariable Long id,
        @PathVariable Long portId,
        @RequestBody(required = false) Map<String, Object> payload,
        Principal principal
    ) {
        String ledMode = payload == null ? "BLINK_BLUE" : String.valueOf(payload.getOrDefault("led_mode", "BLINK_BLUE"));
        return commandDispatchService.dispatchPanelPortLed(id, portId, ledMode, principal == null ? "system" : principal.getName());
    }

    @GetMapping("/api/patch-panel-ports/{id}/events")
    public Map<String, Object> events(@PathVariable Long id) {
        Map<String, Object> port = jdbcTemplate.queryForMap("select panel_id, port_no from nms_patch_panel_ports where id = ?", id);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select *
                from mqtt_messages
                where message_type = 'EVENT'
                  and payload::text ilike ?
                  and payload::text ilike ?
                order by received_at desc
                limit 100
                """,
                "%\"panel_id\":\"" + port.get("panel_id") + "\"%",
                "%\"port_id\":" + port.get("port_no") + "%"
            )
        );
    }

    @GetMapping("/api/patch-panel-ports/{id}/alarms")
    public Map<String, Object> alarms(@PathVariable Long id) {
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select a.*
                from alerts a
                where a.source_type in ('PATCH_PANEL_PORT', 'PANEL_PORT')
                  and a.source_id = ?
                order by a.created_at desc
                limit 100
                """,
                id
            )
        );
    }
}
