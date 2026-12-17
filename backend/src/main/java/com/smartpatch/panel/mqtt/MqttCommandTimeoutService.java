package com.smartpatch.panel.mqtt;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MqttCommandTimeoutService {

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(fixedDelayString = "${app.mqtt.command-timeout-scan-ms:10000}")
    @Transactional
    public void markExpiredCommands() {
        jdbcTemplate.update("""
            update dtu_config_attempts set
                status = case when status = 'PENDING' then 'PUBLISH_FAILED' else 'UNKNOWN' end,
                completed_at = clock_timestamp(),
                error_message = case when status = 'PENDING' then '下发未开始，任务等待超时'
                    when status = 'PUBLISHING' then '发布未能确认，未自动重放'
                    else '等待有效设备响应超时' end
            where status in ('PENDING','PUBLISHING','WAITING_RESPONSE') and expires_at < clock_timestamp()
            """);
        jdbcTemplate.update(
            """
            update mqtt_broadcast_operations
            set status = case when response_count > 0 then 'PARTIAL_TIMEOUT' else 'TIMED_OUT' end,
                completed_at = now(), updated_at = now()
            where status = 'PUBLISHED' and expires_at < now()
            """
        );
        jdbcTemplate.update("""
            update mqtt_broadcast_operations op set status = case
                    when exists (select 1 from dtu_config_attempts a where a.operation_id = op.id and a.status = 'UNKNOWN')
                    then 'TIMED_OUT' else 'FAILED' end,
                error_message = coalesce(error_message, '发布未完成，请查看 DTU 配置任务详情'),
                completed_at = now(), updated_at = now()
            where op.status = 'PUBLISHING' and op.expires_at < now()
                and exists (select 1 from dtu_config_attempts a where a.operation_id = op.id)
                and not exists (select 1 from dtu_config_attempts a where a.operation_id = op.id
                    and a.status in ('PENDING', 'PUBLISHING', 'WAITING_RESPONSE'))
            """);
        List<Map<String, Object>> expired = jdbcTemplate.queryForList(
            """
            select id, command_type
            from commands
            where status in ('pending', 'running', 'awaiting_restart_confirmation')
              and deadline_at is not null
              and deadline_at < now()
            order by id
            limit 500
            """
        );
        for (Map<String, Object> command : expired) {
            Long commandId = ((Number) command.get("id")).longValue();
            int changed = jdbcTemplate.update(
                """
                update commands
                set status = 'timeout', finished_at = now(), responded_at = coalesce(responded_at, now()),
                    response_stage = 'TIMEOUT', result_message = '等待 DTU 响应超时', updated_at = now()
                where id = ? and status in ('pending', 'running', 'awaiting_restart_confirmation')
                """,
                commandId
            );
            if (changed == 0) {
                continue;
            }
            jdbcTemplate.update(
                "insert into command_logs(command_id, status, message) values (?, 'timeout', ?)",
                commandId,
                "等待 DTU 响应超时 commandType=" + command.get("command_type")
            );
            log.warn("MQTT command timeout commandId={} type={} reason=no-DTU-response", commandId, command.get("command_type"));
            if ("SYNC_PORT_MAPPING".equals(command.get("command_type"))
                || "SYNC_ALL_MAPPING".equals(command.get("command_type"))) {
                jdbcTemplate.update(
                    """
                    update nms_patch_panel_ports port
                    set mapping_sync_status = 'FAILED', mapping_last_error_message = '等待 DTU 7.11 response 超时', updated_at = now()
                    from nms_mapping_sync_targets target
                    where target.command_id = ?
                      and target.patch_panel_port_id = port.id
                      and port.pending_mapping_version = target.mapping_version
                    """,
                    commandId
                );
            }
        }
        if (!expired.isEmpty()) {
            log.warn("Marked {} expired MQTT commands", expired.size());
        }
    }
}
