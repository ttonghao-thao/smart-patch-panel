package com.smartpatch.panel.controller;

import com.smartpatch.panel.mqtt.CommandMqttService;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/commands")
@RequiredArgsConstructor
public class CommandActionController {

    private final JdbcTemplate jdbcTemplate;
    private final CommandMqttService commandMqttService;

    @PostMapping("/{id}/run")
    public Map<String, Object> run(@PathVariable Long id) {
        return commandMqttService.publishCommand(id);
    }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id) {
        jdbcTemplate.update(
            "update commands set status = 'failed', finished_at = ?, result_message = 'command cancelled', updated_at = now() where id = ?",
            LocalDateTime.now(),
            id
        );
        jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'failed', 'command cancelled')", id);
        return jdbcTemplate.queryForMap("select * from commands where id = ?", id);
    }
}
