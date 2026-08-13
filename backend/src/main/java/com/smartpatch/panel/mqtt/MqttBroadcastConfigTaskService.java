package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/** Persists the 7.15 broadcast before publication and correlates BROADCAST_CONFIG replies. */
@Service
@RequiredArgsConstructor
public class MqttBroadcastConfigTaskService {

    static final Duration RESPONSE_WINDOW = Duration.ofSeconds(5);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final MqttClientConfigService configService;
    private final NmsOperationAuditService auditService;

    @Transactional
    public Map<String, Object> begin(String requestId, ObjectNode payload, String operator) {
        MqttRuntimeConfig runtime = configService.current();
        String customerId = resolveCustomer(payload.path("customer_id").asText(), runtime);
        payload.put("customer_id", customerId);
        String configVersion = payload.path("config_version").asText();
        Long taskId = jdbcTemplate.queryForObject(
            """
            insert into mqtt_broadcast_config_tasks(request_id, customer_id, config_version, force_apply, items, response_deadline_at, issued_by)
            values (?, ?, ?, ?, ?::jsonb, now() + (? * interval '1 second'), ?)
            returning id
            """,
            Long.class,
            requestId, customerId, configVersion, payload.path("force_apply").asBoolean(false),
            toJson(payload.path("items")), RESPONSE_WINDOW.toSeconds(), operatorName(operator)
        );
        List<Map<String, Object>> targets = jdbcTemplate.queryForList(
            """
            select id, customer_id, code
            from dtu_controllers
            where archived = false
              and (? = '' or customer_id = ?)
            order by customer_id, code
            """,
            customerId, customerId
        );
        for (Map<String, Object> target : targets) {
            jdbcTemplate.update(
                """
                insert into mqtt_broadcast_config_targets(task_id, dtu_id, customer_id, dtu_code)
                values (?, ?, ?, ?)
                """,
                taskId, ((Number) target.get("id")).longValue(), String.valueOf(target.get("customer_id")), String.valueOf(target.get("code"))
            );
        }
        jdbcTemplate.update("update mqtt_broadcast_config_tasks set target_count = ?, updated_at = now() where id = ?", targets.size(), taskId);
        auditService.log(operatorName(operator), "MQTT_BROADCAST_CONFIG_CREATE", "MQTT_BROADCAST_CONFIG_TASK", taskId,
            Map.of("requestId", requestId, "customerId", customerId, "configVersion", configVersion, "targetCount", targets.size()),
            "SUCCESS", "已创建 7.15 批量配置广播任务，等待发布");
        return detailById(taskId, false);
    }

    @Transactional
    public void markPublished(String requestId) {
        jdbcTemplate.update(
            """
            update mqtt_broadcast_config_tasks
            set status = case when target_count = 0 then 'COMPLETED' else 'PUBLISHED' end,
                published_at = now(), updated_at = now()
            where request_id = ?
            """, requestId);
    }

    @Transactional
    public void markFailed(String requestId, RuntimeException error) {
        jdbcTemplate.update("update mqtt_broadcast_config_tasks set status = 'FAILED', error_message = ?, updated_at = now() where request_id = ?",
            message(error), requestId);
    }

    @Transactional
    public boolean handleResponse(String customerId, String dtuCode, String responseMsgId, JsonNode payload) {
        List<Map<String, Object>> tasks = jdbcTemplate.queryForList(
            """
            select task.id, task.config_version
            from mqtt_broadcast_config_tasks task
            join mqtt_broadcast_config_targets target on target.task_id = task.id
            where task.request_id = ? and (task.customer_id = '' or task.customer_id = ?)
              and target.customer_id = ? and target.dtu_code = ?
            """,
            payload.path("original_msg_id").asText(), customerId, customerId, dtuCode
        );
        if (tasks.isEmpty()) return false;
        Map<String, Object> task = tasks.get(0);
        boolean success = payload.path("success").asBoolean(false);
        JsonNode result = payload.path("result");
        int changed = jdbcTemplate.update(
            """
            update mqtt_broadcast_config_targets
            set status = ?, response_msg_id = ?, applied_version = ?, applied_items = ?::jsonb,
                restart_required = ?, error_code = ?, error_message = ?, responded_at = now(), updated_at = now()
            where task_id = ? and customer_id = ? and dtu_code = ? and status = 'PENDING'
            """,
            success ? "SUCCESS" : "FAILED", responseMsgId,
            result.path("applied_version").isTextual() ? result.path("applied_version").asText() : null,
            toJson(result.path("applied_items").isArray() ? result.path("applied_items") : objectMapper.createArrayNode()),
            result.has("restart_required") && !result.get("restart_required").isNull() ? result.get("restart_required").asBoolean() : null,
            payload.path("error_code").asInt(), nullableText(payload, "error_message"),
            ((Number) task.get("id")).longValue(), customerId, dtuCode
        );
        if (changed > 0) refreshCounts(((Number) task.get("id")).longValue());
        return true;
    }

    public Map<String, Object> detail(String requestId) {
        return detailById(requireTaskId(requestId), true);
    }

    public Map<String, Object> latest() {
        List<Long> ids = jdbcTemplate.queryForList("select id from mqtt_broadcast_config_tasks order by created_at desc limit 1", Long.class);
        return ids.isEmpty() ? Map.of("records", List.of()) : detailById(ids.get(0), true);
    }

    private Map<String, Object> detailById(Long taskId, boolean expire) {
        if (expire) expireTargets(taskId);
        Map<String, Object> task = jdbcTemplate.queryForMap("select * from mqtt_broadcast_config_tasks where id = ?", taskId);
        Map<String, Object> result = new LinkedHashMap<>(task);
        result.put("targets", jdbcTemplate.queryForList(
            "select dtu_code, customer_id, status, applied_version, applied_items, restart_required, error_code, error_message, responded_at from mqtt_broadcast_config_targets where task_id = ? order by customer_id, dtu_code",
            taskId));
        result.put("timeoutSeconds", RESPONSE_WINDOW.toSeconds());
        return result;
    }

    private void expireTargets(Long taskId) {
        jdbcTemplate.update(
            """
            update mqtt_broadcast_config_targets target
            set status = 'TIMEOUT', error_message = coalesce(error_message, '等待 7.15 BROADCAST_CONFIG response 超时'), updated_at = now()
            from mqtt_broadcast_config_tasks task
            where task.id = target.task_id and target.task_id = ? and target.status = 'PENDING'
              and task.status <> 'FAILED' and task.response_deadline_at <= now()
            """, taskId);
        refreshCounts(taskId);
    }

    private void refreshCounts(Long taskId) {
        jdbcTemplate.update(
            """
            update mqtt_broadcast_config_tasks task
            set success_count = totals.success_count, failed_count = totals.failed_count, timeout_count = totals.timeout_count,
                status = case when task.status = 'FAILED' then 'FAILED'
                              when totals.pending_count > 0 then 'PUBLISHED'
                              when totals.failed_count > 0 or totals.timeout_count > 0 then 'PARTIAL'
                              else 'COMPLETED' end,
                updated_at = now()
            from (
                select task_id,
                       count(*) filter (where status = 'SUCCESS')::int as success_count,
                       count(*) filter (where status = 'FAILED')::int as failed_count,
                       count(*) filter (where status = 'TIMEOUT')::int as timeout_count,
                       count(*) filter (where status = 'PENDING')::int as pending_count
                from mqtt_broadcast_config_targets where task_id = ? group by task_id
            ) totals
            where task.id = totals.task_id and task.id = ?
            """, taskId, taskId);
    }

    private String resolveCustomer(String requested, MqttRuntimeConfig runtime) {
        String candidate = requested == null ? "" : requested.trim();
        if (!StringUtils.hasText(candidate)) candidate = runtime.customerId() == null ? "" : runtime.customerId().trim();
        if (StringUtils.hasText(runtime.customerId()) && !runtime.customerIds().contains(candidate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "customer_id 未在当前运行 MQTT 配置中启用");
        }
        return candidate;
    }

    private Long requireTaskId(String requestId) {
        try { return jdbcTemplate.queryForObject("select id from mqtt_broadcast_config_tasks where request_id = ?", Long.class, requestId); }
        catch (EmptyResultDataAccessException error) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "批量配置广播任务不存在", error); }
    }
    private String nullableText(JsonNode value, String field) { return value.hasNonNull(field) ? value.get(field).asText() : null; }
    private String operatorName(String operator) { return StringUtils.hasText(operator) ? operator : "system"; }
    private String message(RuntimeException error) { return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(); }
    private String toJson(JsonNode value) { try { return objectMapper.writeValueAsString(value); } catch (JsonProcessingException e) { return "{}"; } }
}
