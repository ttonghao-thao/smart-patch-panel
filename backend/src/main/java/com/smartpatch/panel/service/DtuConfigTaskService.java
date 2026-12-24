package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.CommandMqttService;
import com.smartpatch.panel.mqtt.MqttBroadcastService;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttGateway;
import com.smartpatch.panel.mqtt.MqttProtocolException;
import com.smartpatch.panel.mqtt.MqttProtocolValidator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@Slf4j
public class DtuConfigTaskService {

    private static final String OPEN = "('PENDING','PUBLISHING','WAITING_RESPONSE')";
    private static final String DEVICE_SCOPE = "customer_id = ? and archived = false and record_source = 'MQTT'";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final TaskExecutor executor;
    private final MqttClientConfigService mqtt;
    private final MqttBroadcastService broadcast;
    private final NmsCommandDispatchService commandDispatch;
    private final CommandMqttService commands;

    public DtuConfigTaskService(JdbcTemplate jdbc, ObjectMapper json, PlatformTransactionManager transactions,
                                @Qualifier("dtuConfigExecutor") TaskExecutor executor, MqttClientConfigService mqtt,
                                MqttBroadcastService broadcast, NmsCommandDispatchService commandDispatch,
                                CommandMqttService commands) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = new TransactionTemplate(transactions);
        this.executor = executor;
        this.mqtt = mqtt;
        this.broadcast = broadcast;
        this.commandDispatch = commandDispatch;
        this.commands = commands;
    }

    public Map<String, Object> create(Map<String, Object> payload, String actor, UUID key) {
        Batch batch = prepare(input(payload), actor, key);
        enqueue(batch.dispatches());
        return detail(batch.taskId());
    }

    public Map<String, Object> createLegacy(Map<String, Object> payload, String actor, UUID key) {
        Input input = input(payload);
        Batch batch = prepare(input, actor, key);
        if ("ALL".equals(input.scope())) {
            Map<String, Object> operation;
            if (batch.dispatches().isEmpty()) {
                var attempt = jdbc.queryForMap("""
                    select a.message_id from dtu_config_attempts a join dtu_config_task_targets t on t.id = a.target_id
                    where t.task_id = ? and a.attempt_no = 1 limit 1
                    """, batch.taskId());
                operation = broadcast.configStatus(attempt.get("message_id").toString());
                operation.put("msgId", operation.get("message_id"));
                operation.put("taskId", batch.taskId());
                return operation;
            }
            Dispatch item = batch.dispatches().get(0);
            Map<String, Object> published = publish(item);
            if (!Boolean.TRUE.equals(published.get("success"))) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    published.get("error") + "，任务 CFG-" + batch.taskId());
            }
            return Map.of("msgId", item.messageId(), "topic", published.get("topic"), "type", "CONFIG",
                "status", "PUBLISHED", "expectedCount", batch.targetCount(), "expiresInSeconds", 30, "taskId", batch.taskId());
        }
        var results = new ArrayList<Map<String, Object>>();
        if (batch.dispatches().isEmpty()) {
            for (var row : jdbc.queryForList("""
                select t.dtu_id, c.id, c.command_no, a.published_at, a.status, a.error_message
                from dtu_config_task_targets t join dtu_config_attempts a on a.target_id = t.id and a.attempt_no = 1
                join commands c on c.id = a.command_id where t.task_id = ? order by t.id
                """, batch.taskId())) {
                var result = new LinkedHashMap<String, Object>();
                result.put("dtuId", row.get("dtu_id"));
                result.put("commandId", row.get("id"));
                result.put("commandNo", row.get("command_no"));
                result.put("status", row.get("status"));
                result.put("error", row.get("error_message"));
                result.put("success", row.get("published_at") != null);
                results.add(result);
            }
        } else {
            for (Dispatch item : batch.dispatches()) results.add(publish(item));
        }
        long published = results.stream().filter(row -> Boolean.TRUE.equals(row.get("success"))).count();
        String status = published == batch.targetCount() ? "PUBLISHED" : published == 0 ? "FAILED" : "PARTIAL_FAILED";
        return Map.of("taskId", batch.taskId(), "scope", "SELECTED", "type", "APPLY_DTU_CONFIG", "status", status,
            "expectedCount", batch.targetCount(), "publishedCount", published, "commands", results);
    }

    private Batch prepare(Input input, String actor, UUID key) {
        return tx.execute(transaction -> {
            lock("request:" + actor + ":" + key);
            lock(input.customer());
            var prior = jdbc.queryForList("""
                select id, customer_id, scope, config_version, items::text as items, force_apply
                from dtu_config_tasks where issued_by = ? and request_key = ?
                """, actor, key);
            if (!prior.isEmpty()) {
                var existing = prior.get(0);
                long id = number(existing, "id");
                var deviceIds = jdbc.queryForList("select dtu_id from dtu_config_task_targets where task_id = ? order by dtu_id", Long.class, id);
                if (!input.customer().equals(existing.get("customer_id")) || !input.scope().equals(existing.get("scope"))
                    || !input.version().equals(existing.get("config_version")) || !input.items().equals(node(existing.get("items")))
                    || input.force() != Boolean.TRUE.equals(existing.get("force_apply"))
                    || ("SELECTED".equals(input.scope()) && !input.ids().equals(deviceIds))) {
                    throw conflict("请求标识已用于不同的下发内容");
                }
                return new Batch(id, deviceIds.size(), List.of());
            }
            requireCustomer(input.customer());
            List<Map<String, Object>> devices = snapshot(input);
            Boolean versionConflict = jdbc.queryForObject("""
                select exists(select 1 from dtu_config_tasks where customer_id = ? and config_version = ? and items <> ?::jsonb
                  union all select 1 from mqtt_broadcast_operations
                    where customer_id = ? and config_version = ? and payload->'items' is distinct from ?::jsonb)
                """, Boolean.class, input.customer(), input.version(), input.items().toString(),
                input.customer(), input.version(), input.items().toString());
            if (Boolean.TRUE.equals(versionConflict)) {
                throw conflict("此租户的配置版本已绑定其他参数，请使用新版本");
            }
            for (var device : devices) {
                if (hasOpenAttempt(number(device, "id"))) {
                    throw conflict("DTU " + device.get("code") + " 已有进行中的配置任务");
                }
            }
            long taskId = jdbc.queryForObject("""
                insert into dtu_config_tasks(customer_id,scope,config_version,items,force_apply,issued_by,request_key)
                values (?,?,?,?::jsonb,?,?,?) returning id
                """, Long.class, input.customer(), input.scope(), input.version(), input.items().toString(), input.force(), actor, key);
            ObjectNode params = params(input.version(), input.force(), input.items());
            ObjectNode body = params.deepCopy().put("customer_id", input.customer());
            boolean all = "ALL".equals(input.scope());
            String messageId = all ? "BCAST-" + UUID.randomUUID() : null;
            Long operation = all ? broadcast.prepareConfiguration(messageId, body, devices.size()) : null;
            List<Dispatch> dispatches = new ArrayList<>();
            for (var device : devices) {
                long targetId = jdbc.queryForObject("""
                    insert into dtu_config_task_targets(task_id,dtu_id,dtu_code,dtu_name) values (?,?,?,?) returning id
                    """, Long.class, taskId, device.get("id"), device.get("code"), device.get("name"));
                if (all) {
                    insertAttempt(targetId, number(device, "id"), 1, 1, messageId, operation, null, actor);
                } else {
                    dispatches.add(prepareDirected(taskId, targetId, device, 1, 1, params, actor));
                }
            }
            if (all) dispatches.add(new Dispatch(taskId, null, null, operation, null, messageId, body));
            return new Batch(taskId, devices.size(), dispatches);
        });
    }

    private List<Map<String, Object>> snapshot(Input input) {
        String sql = "select id, code, name, customer_id from dtu_controllers where " + DEVICE_SCOPE;
        List<Object> args = new ArrayList<>();
        args.add(input.customer());
        if ("SELECTED".equals(input.scope())) {
            sql += " and id in (" + placeholders(input.ids().size()) + ")";
            args.addAll(input.ids());
        }
        var result = jdbc.queryForList(sql + " order by id for share", args.toArray());
        if (result.isEmpty() || ("SELECTED".equals(input.scope()) && result.size() != input.ids().size())) {
            throw badRequest("所选 DTU 必须全部属于当前租户且为有效 MQTT 设备");
        }
        return result;
    }

    private Dispatch prepareDirected(long taskId, long targetId, Map<String, Object> device, int attempt, int round,
                                     ObjectNode params, String actor) {
        var command = commandDispatch.prepareDtuConfiguration(device, params, actor);
        long dtu = number(device, "id");
        long id = insertAttempt(targetId, dtu, attempt, round, command.messageId(), null, command.id(), actor);
        return new Dispatch(taskId, id, dtu, null, command.id(), command.messageId(), null);
    }

    private long insertAttempt(long targetId, long dtuId, int attempt, int round, String messageId,
                               Long operation, Long command, String actor) {
        return jdbc.queryForObject("""
            insert into dtu_config_attempts(target_id,dtu_id,attempt_no,round_no,status,message_id,
                operation_id,command_id,issued_by,expires_at)
            values (?,?,?,?,'PENDING',?,?,?,?,clock_timestamp() + interval '5 minutes') returning id
            """, Long.class, targetId, dtuId, attempt, round, messageId, operation, command, actor);
    }

    private void enqueue(List<Dispatch> items) {
        if (items.isEmpty()) return;
        try {
            executor.execute(() -> {
                for (Dispatch item : items) {
                    try {
                        publish(item);
                    } catch (RuntimeException failure) {
                        log.error("Failed to persist DTU configuration publication for {} exception={}", item.messageId(), FailureDetails.describe(failure));
                    }
                }
            });
        } catch (TaskRejectedException error) {
            for (Dispatch item : items) {
                finish(item, "PUBLISH_FAILED", "下发队列已满，未发送");
            }
        }
    }

    private Map<String, Object> publish(Dispatch item) {
        var result = new LinkedHashMap<String, Object>();
        if (item.dtuId() != null) result.put("dtuId", item.dtuId());
        if (!claim(item)) {
            result.put("success", false);
            result.put("error", "状态已变化，未发送");
            return result;
        }
        try {
            if (item.operationId() != null) {
                String topic = broadcast.publishConfiguration(item.messageId(), item.body());
                result.put("topic", topic);
            } else {
                result.put("commandId", item.commandId());
                result.put("commandNo", item.messageId());
                result.put("commandType", "APPLY_DTU_CONFIG");
                result.put("publish", commands.publishPreparedConfiguration(item.commandId()));
            }
        } catch (RuntimeException error) {
            log.warn("DTU configuration publish failed commandId={} operationId={} exception={}",
                item.commandId(), item.operationId(), FailureDetails.describe(error));
            String message = error instanceof MqttGateway.PublishRejected ? error.getMessage() : "发布结果不确定，等待合法回包";
            finish(item, error instanceof MqttGateway.PublishRejected ? "PUBLISH_FAILED" : "UNKNOWN", message);
            result.put("success", false);
            result.put("error", message);
            return result;
        }
        finish(item, "WAITING_RESPONSE", null);
        result.put("success", true);
        return result;
    }

    private boolean claim(Dispatch item) {
        return Boolean.TRUE.equals(tx.execute(transaction -> {
            String customer = jdbc.queryForObject("select customer_id from dtu_config_tasks where id = ?", String.class, item.taskId());
            lock(customer);
            if (!mqtt.isCustomerAllowed(customer)) {
                finish(item, "PUBLISH_FAILED", "当前 MQTT 配置不允许向该租户发送");
                return false;
            }
            String criterion = item.operationId() != null ? "a.operation_id = ?" : "a.id = ?";
            long id = item.operationId() != null ? item.operationId() : item.attemptId();
            var scoped = jdbc.queryForList("""
                select a.status, a.attempt_no, target.status as target_status, d.id as active_dtu
                from dtu_config_attempts a join dtu_config_target_status target on target.id = a.target_id
                left join dtu_controllers d on d.id = target.dtu_id and d.code = target.dtu_code
                    and d.customer_id = ? and d.archived = false and d.record_source = 'MQTT'
                where """ + " " + criterion + " for update of a", customer, id);
            if (scoped.isEmpty() || scoped.stream().anyMatch(row -> !"PENDING".equals(row.get("status")))) return false;
            if (scoped.stream().anyMatch(row -> row.get("active_dtu") == null || "SUCCESS".equals(row.get("target_status")))) {
                finish(item, "PUBLISH_FAILED", "设备身份或执行状态已变化，未发送");
                return false;
            }
            int deadline = item.operationId() != null ? 30 : 60;
            int changed = jdbc.update("update dtu_config_attempts a set status = 'PUBLISHING', expires_at = clock_timestamp() + (? * interval '1 second') where "
                + criterion + " and status = 'PENDING' and expires_at > now()", deadline, id);
            if (changed != scoped.size()) {
                transaction.setRollbackOnly();
                return false;
            }
            jdbc.update("update dtu_config_tasks set started_at = coalesce(started_at, clock_timestamp()) where id = ?", item.taskId());
            return true;
        }));
    }

    private void finish(Dispatch item, String state, String error) {
        tx.executeWithoutResult(transaction -> {
            boolean published = "WAITING_RESPONSE".equals(state);
            if (!published) {
                log.warn("DTU configuration incomplete attemptId={} operationId={} state={}", item.attemptId(), item.operationId(), state);
            }
            boolean definite = "PUBLISH_FAILED".equals(state);
            String criterion = item.operationId() != null ? "operation_id = ?" : "id = ?";
            long id = item.operationId() != null ? item.operationId() : item.attemptId();
            jdbc.update("""
                update dtu_config_attempts set
                    status = case when status in ('PENDING','PUBLISHING') then ? else status end,
                    published_at = case when ? then clock_timestamp() else published_at end,
                    completed_at = case when status in ('PENDING','PUBLISHING') and not ? then clock_timestamp() else completed_at end,
                    error_message = case when status in ('PENDING','PUBLISHING') then ? else error_message end,
                    expires_at = case when status = 'PUBLISHING' and ? then clock_timestamp() + (? * interval '1 second') else expires_at end
                where """ + " " + criterion, state, published, published, error, published, item.operationId() == null ? 60 : 30, id);
            if (item.operationId() != null) {
                jdbc.update("""
                    update mqtt_broadcast_operations op set
                        response_count = (select count(*) from dtu_config_attempts a where a.operation_id = op.id and a.response_id is not null),
                        status = case when ? then case when op.expected_count <=
                            (select count(*) from dtu_config_attempts a where a.operation_id = op.id and a.response_id is not null)
                            then 'COMPLETED' else 'PUBLISHED' end when ? then 'FAILED' else 'PUBLISHING' end,
                        published_at = case when ? then clock_timestamp() else published_at end,
                        expires_at = clock_timestamp() + interval '30 seconds', error_message = ?, updated_at = now()
                    where id = ?
                    """, published, definite, published, error, item.operationId());
            } else if (!published) {
                jdbc.update("""
                    update commands set status = case when ? then 'failed' else 'running' end,
                        result_message = ?, error_message = ?, updated_at = now(),
                        finished_at = case when ? then now() end, deadline_at = now() + interval '60 seconds'
                    where id = ? and status = 'pending'
                    """, definite, error, error, definite, item.commandId());
            }
        });
    }

    public Map<String, Object> detail(long id) {
        var result = jdbc.queryForList("""
            select t.*, items::text as items_json from dtu_config_task_summary t where id = ?
            """, id);
        if (result.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "配置下发任务不存在");
        var row = new LinkedHashMap<>(result.get(0));
        row.put("items", node(row.remove("items_json")));
        row.remove("request_key");
        return row;
    }

    public Map<String, Object> history(int current, int size, String customer, String version, String scope, String status,
                                       String dtuCode, java.time.LocalDate from, java.time.LocalDate to) {
        var args = new ArrayList<Object>();
        var filter = new StringBuilder(" from dtu_config_task_summary t where true");
        equalsFilter(filter, args, "t.customer_id", customer);
        equalsFilter(filter, args, "t.config_version", version);
        equalsFilter(filter, args, "t.scope", scope);
        equalsFilter(filter, args, "t.status", status);
        if (dtuCode != null && !dtuCode.isBlank()) {
            filter.append(" and exists (select 1 from dtu_config_task_targets target where target.task_id = t.id and target.dtu_code ilike ?)");
            args.add("%" + dtuCode.trim() + "%");
        }
        if (from != null) {
            filter.append(" and created_at >= ?");
            args.add(from);
        }
        if (to != null) {
            filter.append(" and created_at < ?");
            args.add(to.plusDays(1));
        }
        return page("""
            select t.id, t.task_no, t.customer_id, t.scope, t.config_version, t.status, t.issued_by, t.created_at,
                   t.last_retry_at, t.target_count, t.success_count, t.failed_count, t.unknown_count, t.waiting_count
            """, filter.toString(), "t.created_at desc, t.id desc", args, current, size);
    }

    public Map<String, Object> targets(long id, String status, int current, int size) {
        detail(id);
        var args = new ArrayList<Object>(List.of(id));
        var filter = new StringBuilder(" from dtu_config_target_status where task_id = ?");
        equalsFilter(filter, args, "status", status);
        return page("select *", filter.toString(), "dtu_code, id", args, current, size);
    }

    public Map<String, Object> attempts(long id, Long target, int current, int size) {
        detail(id);
        var args = new ArrayList<Object>(List.of(id));
        String filter = """
            from dtu_config_attempts a join dtu_config_task_targets target on target.id = a.target_id
            left join commands c on c.id = a.command_id
            left join mqtt_messages message on message.id = a.response_id where target.task_id = ?
            """;
        if (target != null) {
            filter += " and target.id = ?";
            args.add(target);
        }
        return page("""
            select a.*, c.command_no, target.dtu_code, message.topic as response_topic,
                jsonb_build_object('original_msg_id', message.payload#>'{payload,original_msg_id}',
                    'command', message.payload#>'{payload,command}', 'success', message.payload#>'{payload,success}',
                    'error_code', message.payload#>'{payload,error_code}',
                    'applied_version', message.payload#>'{payload,result,applied_version}',
                    'applied_items', message.payload#>'{payload,result,applied_items}')::text as response_evidence,
                message.msg_id as response_message_id
            """, filter, "a.id desc", args, current, size);
    }

    public Map<String, Object> legacy(int current, int size) {
        return page("""
            select legacy.*
            """, """
            from (
                select op.message_id, op.customer_id, op.config_version, null::varchar as dtu_code,
                    op.created_at, 'ALL' as scope, op.status as transport_status, op.expected_count
                from mqtt_broadcast_operations op
                where op.operation_type = 'BROADCAST_CONFIG'
                    and not exists (select 1 from dtu_config_attempts a where a.operation_id = op.id)
                union all
                select c.command_no, c.customer_id, null, c.dtu_code, c.created_at, 'SELECTED', c.status, null
                from commands c
                where c.command_type = 'APPLY_DTU_CONFIG'
                    and not exists (select 1 from dtu_config_attempts a where a.command_id = c.id)
            ) legacy
            """, "legacy.created_at desc, legacy.message_id", new ArrayList<>(), current, size);
    }

    // A retry resends through the directed APPLY_DTU_CONFIG command, which protocol v3 no longer defines.
    // The directed retry stays implemented so it can be reopened once the firmware supports the command again.
    private static final boolean DIRECTED_RETRY_SUPPORTED = false;
    private static final String RETRY_CLOSED = "当前 DTU 固件不支持定向重试，请按租户重新下发配置";

    public Map<String, Object> retryPreview(long taskId, List<Long> targets) {
        if (DIRECTED_RETRY_SUPPORTED) {
            return retryPreviewDirected(taskId, targets);
        }
        throw conflict(RETRY_CLOSED);
    }

    public JsonNode retry(long taskId, Map<Long, Long> expectedAttempts, boolean confirmForce, UUID key, String actor) {
        if (DIRECTED_RETRY_SUPPORTED) {
            return retryDirected(taskId, expectedAttempts, confirmForce, key, actor);
        }
        throw conflict(RETRY_CLOSED);
    }

    private Map<String, Object> retryPreviewDirected(long taskId, List<Long> targets) {
        if (targets != null && (targets.size() > 10000 || targets.stream().anyMatch(target -> target == null || target <= 0))) {
            throw badRequest("重试目标清单无效");
        }
        var task = detail(taskId);
        return Map.of("task", task, "targets", eligibility(task, targets));
    }

    private JsonNode retryDirected(long taskId, Map<Long, Long> expectedAttempts, boolean confirmForce, UUID key, String actor) {
        if (expectedAttempts == null || expectedAttempts.isEmpty() || expectedAttempts.size() > 10000
            || expectedAttempts.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getKey() <= 0
                || entry.getValue() == null || entry.getValue() <= 0)) {
            throw badRequest("请从重试预览中选择目标");
        }
        ObjectNode requested = json.createObjectNode().put("confirmForce", confirmForce);
        requested.set("targets", json.valueToTree(expectedAttempts));
        RetryBatch batch = tx.execute(transaction -> {
            var task = detail(taskId);
            String customer = task.get("customer_id").toString();
            lock(customer);
            var previous = jdbc.queryForList("""
                select issued_by, requested_targets = ?::jsonb as same_request, result::text result
                from dtu_config_retry_requests where task_id = ? and request_key = ?
                """, requested.toString(), taskId, key);
            if (!previous.isEmpty()) {
                var stored = previous.get(0);
                if (!actor.equals(stored.get("issued_by")) || !Boolean.TRUE.equals(stored.get("same_request"))) {
                    throw conflict("重试请求标识已被用于其他操作");
                }
                return new RetryBatch(node(stored.get("result")), List.of());
            }
            boolean force = Boolean.TRUE.equals(task.get("force_apply"));
            if (force && !confirmForce) throw badRequest("原任务已启用强制应用，请重新确认");
            requireCustomer(customer);
            var targets = eligibility(task, List.copyOf(expectedAttempts.keySet()));
            ObjectNode params = params(task.get("config_version").toString(), force, (JsonNode) task.get("items"));
            int round = jdbc.queryForObject("""
                select coalesce(max(a.round_no), 0) + 1 from dtu_config_attempts a
                join dtu_config_task_targets t on t.id = a.target_id where t.task_id = ?
                """, Integer.class, taskId);
            var dispatches = new ArrayList<Dispatch>();
            var skipped = new ArrayList<Map<String, Object>>();
            for (var target : targets) {
                long id = number(target, "id");
                String reason = (String) target.get("reason");
                if (reason == null && !expectedAttempts.get(id).equals(number(target, "attempt_id"))) {
                    reason = "尝试已更新，请重新预览";
                }
                if (reason != null) {
                    skipped.add(Map.of("targetId", id, "dtuCode", target.get("dtu_code"), "reason", reason));
                    continue;
                }
                var devices = jdbc.queryForList(
                    "select id, code, customer_id from dtu_controllers where id = ? and code = ? and " + DEVICE_SCOPE + " for share",
                    target.get("dtu_id"), target.get("dtu_code"), customer);
                if (devices.isEmpty()) {
                    skipped.add(Map.of("targetId", id, "dtuCode", target.get("dtu_code"), "reason", "设备身份在确认前已变化"));
                    continue;
                }
                dispatches.add(prepareDirected(taskId, id, devices.get(0), ((Number) target.get("attempt_no")).intValue() + 1,
                    round, params, actor));
            }
            if (!dispatches.isEmpty()) jdbc.update("update dtu_config_tasks set last_retry_at = clock_timestamp() where id = ?", taskId);
            ObjectNode result = json.createObjectNode().put("taskId", taskId).put("accepted", dispatches.size());
            result.set("skipped", json.valueToTree(skipped));
            jdbc.update("""
                insert into dtu_config_retry_requests(task_id,request_key,issued_by,requested_targets,result)
                values (?,?,?,?::jsonb,?::jsonb)
                """, taskId, key, actor, requested.toString(), result.toString());
            return new RetryBatch(result, dispatches);
        });
        enqueue(batch.dispatches());
        return batch.result();
    }

    private List<Map<String, Object>> eligibility(Map<String, Object> task, List<Long> selected) {
        long taskId = number(task, "id");
        var args = new ArrayList<Object>(List.of(taskId));
        String filter = "";
        if (selected != null && !selected.isEmpty()) {
            filter = " and t.id in (" + placeholders(selected.size()) + ")";
            args.addAll(selected);
        } else {
            filter = " and t.status in ('PUBLISH_FAILED', 'EXECUTION_FAILED', 'UNKNOWN')";
        }
        var rows = jdbc.queryForList("""
            select t.*, a.error_code, a.error_message, a.response_id,
                exists (select 1 from dtu_controllers d where d.id = t.dtu_id and d.code = t.dtu_code
                    and d.customer_id = task.customer_id and not d.archived and d.record_source = 'MQTT') as available,
                exists (select 1 from dtu_config_task_targets other
                    where other.dtu_id = t.dtu_id and other.task_id > task.id)
                or exists (select 1 from dtu_config_attempts open where open.dtu_id = t.dtu_id
                    and open.target_id <> t.id and open.status in ('PENDING','PUBLISHING','WAITING_RESPONSE'))
                or exists (select 1 from dtu_config_tasks newer where newer.customer_id = task.customer_id
                    and newer.scope = 'ALL' and newer.id > task.id)
                as conflict
            from dtu_config_target_status t join dtu_config_tasks task on task.id = t.task_id
            join dtu_config_attempts a on a.id = t.attempt_id
            where t.task_id = ?
            """ + filter + " order by t.dtu_code, t.id", args.toArray());
        if (selected != null && !selected.isEmpty() && rows.size() != new java.util.HashSet<>(selected).size()) {
            throw badRequest("重试目标不属于当前任务");
        }
        boolean tenantAllowed = mqtt.isCustomerAllowed(task.get("customer_id").toString());
        for (var row : rows) {
            String status = row.get("status").toString();
            String reason = null;
            if (!List.of("PUBLISH_FAILED", "EXECUTION_FAILED", "UNKNOWN").contains(status)) {
                reason = "目标已成功或正在下发";
            } else if (!tenantAllowed || !Boolean.TRUE.equals(row.get("available"))) {
                reason = "设备、租户归属或 MQTT 运行配置已失效";
            } else if (Boolean.TRUE.equals(row.get("conflict"))) {
                reason = "存在较新或进行中的配置任务，需人工核查版本";
            } else if (row.get("actual_version") != null && !task.get("config_version").equals(row.get("actual_version"))) {
                reason = "设备回包的配置版本与原任务不一致";
            } else if (row.get("error_code") instanceof Number code && code.intValue() == 1011) {
                reason = "设备拒绝同版本应用，参数是否生效需人工核查";
            } else if (Boolean.TRUE.equals(task.get("force_apply")) && !"PUBLISH_FAILED".equals(status)
                && !(row.get("error_code") instanceof Number code && List.of(1012, 1013, 1014).contains(code.intValue()))) {
                reason = "强制应用的前次执行结果无法证明安全重试";
            }
            row.put("reason", reason);
            row.put("eligible", reason == null);
        }
        return rows;
    }

    private void equalsFilter(StringBuilder filter, ArrayList<Object> args, String column, String value) {
        if (value != null && !value.isBlank()) {
            filter.append(" and ").append(column).append(" = ?");
            args.add(value.trim());
        }
    }

    private Map<String, Object> page(String select, String filter, String order, ArrayList<Object> args, int current, int size) {
        int page = Math.max(current, 1);
        int limit = Math.min(200, Math.max(size, 1));
        Long total = jdbc.queryForObject("select count(*) " + filter, Long.class, args.toArray());
        args.add(limit);
        args.add((page - 1L) * limit);
        var rows = jdbc.queryForList(select + " " + filter + " order by " + order + " limit ? offset ?", args.toArray());
        return Map.of("records", rows, "total", total, "current", page, "size", limit);
    }

    private Input input(Map<String, Object> payload) {
        ObjectNode body = json.valueToTree(payload == null ? Map.of() : payload);
        if (!body.path("customer_id").isTextual() || !body.path("config_version").isTextual()) {
            throw badRequest("请选择租户并填写配置版本");
        }
        String customer = body.path("customer_id").asText().trim();
        String version = body.path("config_version").asText().trim();
        String scope = body.path("scope").asText("ALL").trim().toUpperCase(Locale.ROOT);
        if (customer.isEmpty() || customer.length() > 128 || version.isEmpty() || version.length() > 128) {
            throw badRequest("租户和配置版本须为 1 至 128 个字符");
        }
        if (!List.of("ALL", "SELECTED").contains(scope)) throw badRequest("下发范围必须为 ALL 或 SELECTED");
        // Protocol v3 has no APPLY_DTU_CONFIG: a DTU can only be configured through the tenant broadcast.
        if ("SELECTED".equals(scope)) throw badRequest("当前 DTU 固件不支持指定设备下发，请选择全部 DTU");
        try {
            MqttProtocolValidator.validateConfigPayload(body);
        } catch (MqttProtocolException error) {
            throw badRequest(error.getMessage());
        }
        JsonNode items = body.get("items");
        var ids = new TreeSet<Long>();
        if ("SELECTED".equals(scope)) {
            JsonNode requested = body.path("dtu_ids");
            if (!requested.isArray() || requested.isEmpty() || requested.size() > 10000) {
                throw badRequest("请选择有效的 DTU 清单");
            }
            for (JsonNode id : requested) {
                if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong() <= 0) throw badRequest("DTU ID 无效");
                ids.add(id.asLong());
            }
        }
        return new Input(customer, scope, version, items, body.path("force_apply").asBoolean(false), List.copyOf(ids));
    }

    private boolean hasOpenAttempt(long dtuId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from dtu_config_attempts where dtu_id = ? and status in " + OPEN + ")", Boolean.class, dtuId));
    }

    private ObjectNode params(String version, boolean force, JsonNode items) {
        ObjectNode body = json.createObjectNode().put("config_version", version).put("force_apply", force);
        body.set("items", items);
        return body;
    }

    private void requireCustomer(String customer) {
        if (!mqtt.isCustomerAllowed(customer)) throw conflict("当前 MQTT 运行配置不允许此租户");
    }

    private void lock(String scope) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 6489135))", rs -> null, scope);
    }

    private String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private long number(Map<String, Object> row, String name) {
        return ((Number) row.get(name)).longValue();
    }

    private JsonNode node(Object text) {
        try {
            return json.readTree(String.valueOf(text));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Invalid persisted DTU configuration JSON", error);
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record RetryBatch(JsonNode result, List<Dispatch> dispatches) {}
    private record Input(String customer, String scope, String version, JsonNode items, boolean force, List<Long> ids) {}
    private record Dispatch(long taskId, Long attemptId, Long dtuId, Long operationId, Long commandId,
                            String messageId, ObjectNode body) {}
    private record Batch(long taskId, int targetCount, List<Dispatch> dispatches) {}
}
