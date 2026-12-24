package com.smartpatch.panel.mqtt;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Correlates the status-topic replies defined by MQTT protocol v3 section 4 without
 * changing the wire protocol. A DTU may have only one outstanding query of a given
 * response kind: periodic STATUS samples carry no original_msg_id, and the query
 * replies that do carry it (v3 1.4) are not used for correlation.
 */
@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class MqttStatusCommandTracker {

    public static final String PANEL_STATUS = "PATCH_PANEL_STATUS";
    public static final String JUMPER_STATUS = "JUMPER_STATUS";
    public static final String ENV_SENSOR = "ENV_SENSOR";
    public static final String DTU_STATUS = "DTU_STATUS";

    private final JdbcTemplate jdbcTemplate;

    public boolean isStatusTopicCommand(String commandType) {
        return responseKind(commandType) != null;
    }

    // A status reply can reach the inbox before the publishing transaction commits.
    public void lockDtu(Long dtuId) {
        jdbcTemplate.queryForObject("select id from dtu_controllers where id = ? for no key update", Long.class, dtuId);
    }

    public void register(Long commandId, Long dtuId, String commandType, String target) {
        String kind = responseKind(commandType);
        if (kind == null) {
            return;
        }
        Integer active = jdbcTemplate.queryForObject(
            """
                select count(*)
                from commands
                where target_type = 'DTU' and target_id = ? and command_type = ?
                  and status in ('pending', 'running') and id <> ?
                """,
            Integer.class,
            dtuId,
            commandType,
            commandId
        );
        if (active != null && active > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该 DTU 已有同类型查询正在等待状态响应");
        }
        if (PANEL_STATUS.equals(kind) && "all".equals(target)) {
            List<String> panelIds = jdbcTemplate.queryForList(
                "select panel_id from dtu_panels where dtu_id = ? and active = true order by panel_id",
                String.class,
                dtuId
            );
            if (panelIds.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前 DTU 没有活动配线架，无法查询全部配线架状态");
            }
            panelIds.forEach(panelId -> addExpectation(commandId, kind, panelId));
        } else {
            addExpectation(commandId, kind, PANEL_STATUS.equals(kind) ? target : null);
        }
    }

    public Long complete(Long dtuId, String kind, String panelId, String mqttMsgId) {
        List<Map<String, Object>> matches = jdbcTemplate.queryForList(
            """
                select expectation.id as expectation_id, expectation.command_id
                from command_status_expectations expectation
                join commands command on command.id = expectation.command_id
                where command.target_type = 'DTU'
                  and command.target_id = ?
                  and command.status = 'running'
                  and command.published_at <= now()
                  and (command.deadline_at is null or command.deadline_at >= now())
                  and expectation.response_kind = ?
                  and expectation.panel_id is not distinct from ?
                  and expectation.fulfilled_at is null
                order by command.published_at desc, command.id desc
                limit 1
                """,
            dtuId,
            kind,
            panelId
        );
        if (matches.isEmpty()) {
            return null;
        }
        Map<String, Object> match = matches.get(0);
        Long expectationId = ((Number) match.get("expectation_id")).longValue();
        Long commandId = ((Number) match.get("command_id")).longValue();
        int fulfilled = jdbcTemplate.update(
            "update command_status_expectations set fulfilled_at = now(), mqtt_msg_id = ? where id = ? and fulfilled_at is null",
            mqttMsgId,
            expectationId
        );
        if (fulfilled == 0) {
            return null;
        }
        Integer remaining = jdbcTemplate.queryForObject(
            "select count(*) from command_status_expectations where command_id = ? and fulfilled_at is null",
            Integer.class,
            commandId
        );
        Integer total = jdbcTemplate.queryForObject(
            "select count(*) from command_status_expectations where command_id = ?",
            Integer.class,
            commandId
        );
        int completed = Math.max(0, (total == null ? 0 : total) - (remaining == null ? 0 : remaining));
        String message = "收到 " + kind + " 状态响应（" + completed + "/" + (total == null ? 0 : total) + "）";
        jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'running', ?)", commandId, message);
        if (remaining != null && remaining == 0) {
            jdbcTemplate.update(
                "update commands set status = 'success', responded_at = now(), finished_at = now(), result_message = ?, updated_at = now() where id = ? and status = 'running'",
                message,
                commandId
            );
            jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'success', ?)", commandId, message);
        } else {
            jdbcTemplate.update("update commands set result_message = ?, updated_at = now() where id = ?", message, commandId);
        }
        return commandId;
    }

    public void timeoutIfExpired(Long commandId) {
        int changed = jdbcTemplate.update(
            """
                update commands
                set status = 'timeout', finished_at = now(), responded_at = coalesce(responded_at, now()),
                    response_stage = 'TIMEOUT', result_message = '等待 DTU 响应超时', updated_at = now()
                where id = ? and status in ('pending', 'running', 'awaiting_restart_confirmation')
                  and (deadline_at < now() or (deadline_at is null and published_at < now() - interval '60 seconds'))
                """,
            commandId
        );
        if (changed > 0) {
            log.warn("MQTT command timeout commandId={} reason=no-DTU-response", commandId);
            jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'timeout', ?)", commandId, "等待 DTU 响应超时");
            jdbcTemplate.update(
                """
                update nms_patch_panel_ports port
                set mapping_sync_status = 'FAILED', mapping_last_error_message = '等待 DTU 3.8 response 超时', updated_at = now()
                from nms_mapping_sync_targets target
                where target.command_id = ?
                  and target.patch_panel_port_id = port.id
                  and port.pending_mapping_version = target.mapping_version
                """,
                commandId
            );
        }
    }

    private void addExpectation(Long commandId, String kind, String panelId) {
        jdbcTemplate.update(
            """
                insert into command_status_expectations(command_id, response_kind, panel_id)
                values (?, ?, ?)
                on conflict do nothing
                """,
            commandId,
            kind,
            panelId
        );
    }

    private String responseKind(String commandType) {
        return switch (commandType) {
            case "READ_PANEL_STATUS" -> PANEL_STATUS;
            case "QUERY_JUMPER_STATUS" -> JUMPER_STATUS;
            case "QUERY_ENV_SENSOR" -> ENV_SENSOR;
            case "QUERY_DTU_STATUS" -> DTU_STATUS;
            default -> null;
        };
    }
}
