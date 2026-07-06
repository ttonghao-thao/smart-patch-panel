package com.smartpatch.panel.controller;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks")
@RequiredArgsConstructor
public class WebhookActionController {

    private final JdbcTemplate jdbcTemplate;

    @PostMapping("/{id}/test")
    public Map<String, Object> test(@PathVariable Long id) {
        Map<String, Object> webhook = jdbcTemplate.queryForMap("select * from webhook_configs where id = ?", id);
        return jdbcTemplate.queryForMap(
            """
                insert into webhook_deliveries(webhook_id, event_type, payload, response_code, response_body, retry_count, status)
                values (?, 'TEST', ?, 200, ?, 0, 'success')
                returning *
                """,
            id,
            "{\"event\":\"TEST\",\"webhook\":\"" + webhook.get("name") + "\"}",
            "mock delivery accepted"
        );
    }
}
