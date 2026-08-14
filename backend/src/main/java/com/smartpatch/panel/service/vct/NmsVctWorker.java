package com.smartpatch.panel.service.vct;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
@Slf4j
public class NmsVctWorker {

    private final JdbcTemplate jdbcTemplate;
    private final VctCredentialCipher credentialCipher;
    private final SwitchCliClient cliClient;
    private final VctResultParser resultParser;
    private final ObjectMapper objectMapper;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;
    private final PlatformTransactionManager transactionManager;

    @Value("${app.nms.vct.max-output-chars:50000}")
    private int maxOutputChars;

    @Async("vctExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(VctJobRequested event) {
        execute(event.jobId());
    }

    public void execute(Long jobId) {
        int claimed = jdbcTemplate.update(
            "update nms_vct_jobs set status = 'RUNNING', started_at = now(), updated_at = now() where id = ? and status = 'PENDING'",
            jobId
        );
        if (claimed == 0) {
            return;
        }

        Map<String, Object> context;
        try {
            context = loadContext(jobId);
            VctVendorProfile profile = VctVendorProfile.parse(text(context.get("vendor_profile")));
            SwitchCliClient.Target target = new SwitchCliClient.Target(
                text(context.get("mgmt_ip")),
                integer(context.get("ssh_port")),
                text(context.get("username")),
                credentialCipher.decrypt(text(context.get("encrypted_password"))),
                text(context.get("host_key_fingerprint")),
                integer(context.get("connect_timeout_seconds")),
                integer(context.get("command_timeout_seconds"))
            );
            String rawOutput = cliClient.execute(target, profile.vctCommands(interfaceName(context)));
            VctParsedResult parsed = resultParser.parse(rawOutput);
            complete(jobId, context, parsed, truncate(rawOutput));
        } catch (RuntimeException error) {
            log.warn("VCT SSH execution failed jobId={}", jobId, error);
            fail(jobId, safeMessage(error));
        }
    }

    private Map<String, Object> loadContext(Long jobId) {
        return jdbcTemplate.queryForMap(
            """
            select j.id as job_id, j.switch_id, j.switch_port_id, j.trigger_type,
                   j.trigger_alert_id, j.trigger_work_order_id, j.requested_by,
                   sw.customer_id, sw.switch_code, sw.switch_name, sw.mgmt_ip,
                   sp.if_name, sp.if_descr, sp.port_no, sp.port_type,
                   cfg.vendor_profile, cfg.ssh_port, cfg.username, cfg.encrypted_password,
                   cfg.host_key_fingerprint, cfg.connect_timeout_seconds, cfg.command_timeout_seconds
            from nms_vct_jobs j
            join nms_switches sw on sw.id = j.switch_id
            join nms_switch_ports sp on sp.id = j.switch_port_id and sp.switch_id = j.switch_id
            join nms_switch_cli_configs cfg on cfg.switch_id = j.switch_id and cfg.enabled = true
            where j.id = ?
            """,
            jobId
        );
    }

    private void complete(Long jobId, Map<String, Object> context, VctParsedResult parsed, String rawOutput) {
        String jobStatus = switch (parsed.resultStatus()) {
            case "NORMAL", "FAULT" -> "COMPLETED";
            case "UNSUPPORTED" -> "UNSUPPORTED";
            default -> "FAILED";
        };
        String errorMessage = "FAILED".equals(jobStatus) ? parsed.message() : null;
        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("source", "SSH_CLI");
        resultPayload.put("profile", context.get("vendor_profile"));
        resultPayload.put("resultStatus", parsed.resultStatus());
        resultPayload.put("pairs", parsed.pairs());
        resultPayload.put("cableLengthMeters", parsed.cableLengthMeters());
        resultPayload.put("faultDistanceMeters", parsed.faultDistanceMeters());
        resultPayload.put("message", parsed.message());
        resultPayload.put("rawOutput", rawOutput);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.update(
                """
                insert into nms_vct_test_records(
                    customer_id, switch_id, switch_port_id, job_id, trigger_type,
                    trigger_alert_id, trigger_work_order_id, pair_status_json,
                    cable_length_m, fault_distance_m, raw_result, result_status, test_status,
                    error_message, tested_by, test_time
                ) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?, ?, ?, ?, now())
                """,
                context.get("customer_id"), context.get("switch_id"), context.get("switch_port_id"), jobId,
                context.get("trigger_type"), context.get("trigger_alert_id"), context.get("trigger_work_order_id"),
                toJson(parsed.pairs()), parsed.cableLengthMeters(),
                parsed.faultDistanceMeters(), toJson(resultPayload), parsed.resultStatus(), jobStatus,
                errorMessage, context.get("requested_by")
            );
            jdbcTemplate.update(
                """
                update nms_vct_jobs
                set status = ?, error_message = ?, finished_at = now(), result_json = ?::jsonb,
                    message = ?, updated_at = now()
                where id = ?
                """,
                jobStatus, errorMessage, toJson(resultPayload), parsed.message(), jobId
            );
        });

        if ("COMPLETED".equals(jobStatus)) {
            healthService.markSuccess("VCT_WORKER", "VCT CLI/SSH 线缆检测", Map.of("jobId", jobId, "result", parsed.resultStatus()));
        } else {
            healthService.markFailure(
                "VCT_WORKER",
                "VCT CLI/SSH 线缆检测",
                new IllegalStateException(parsed.message()),
                Map.of("jobId", jobId, "result", parsed.resultStatus())
            );
        }
        auditService.log(
            text(context.get("requested_by")),
            "VCT_TEST",
            "SWITCH_PORT",
            context.get("switch_port_id"),
            safeAuditPayload(jobId, context, parsed),
            jobStatus,
            parsed.message()
        );
    }

    private void fail(Long jobId, String message) {
        Map<String, Object> job = jdbcTemplate.queryForMap(
            """
            select switch_id, switch_port_id, trigger_type, trigger_alert_id,
                   trigger_work_order_id, requested_by
            from nms_vct_jobs where id = ?
            """,
            jobId
        );
        Map<String, Object> rawResult = Map.of("source", "SSH_CLI", "resultStatus", "FAILED", "message", message);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.update(
                """
                insert into nms_vct_test_records(
                    switch_id, switch_port_id, job_id, trigger_type, trigger_alert_id,
                    trigger_work_order_id, raw_result, result_status, test_status,
                    error_message, tested_by, test_time
                ) values (?, ?, ?, ?, ?, ?, ?::jsonb, 'FAILED', 'FAILED', ?, ?, now())
                """,
                job.get("switch_id"), job.get("switch_port_id"), jobId, job.get("trigger_type"),
                job.get("trigger_alert_id"), job.get("trigger_work_order_id"), toJson(rawResult),
                message, job.get("requested_by")
            );
            jdbcTemplate.update(
                """
                update nms_vct_jobs
                set status = 'FAILED', error_message = ?, message = ?, result_json = ?::jsonb,
                    finished_at = now(), updated_at = now()
                where id = ?
                """,
                message, message, toJson(rawResult), jobId
            );
        });
        healthService.markFailure(
            "VCT_WORKER",
            "VCT CLI/SSH 线缆检测",
            new IllegalStateException(message),
            Map.of("jobId", jobId)
        );
        auditService.log(
            text(job.get("requested_by")), "VCT_TEST", "SWITCH_PORT", job.get("switch_port_id"),
            failureAuditPayload(jobId, job), "FAILED", message
        );
    }

    private Map<String, Object> failureAuditPayload(Long jobId, Map<String, Object> job) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", jobId);
        payload.put("switchId", job.get("switch_id"));
        return payload;
    }

    private Map<String, Object> safeAuditPayload(Long jobId, Map<String, Object> context, VctParsedResult parsed) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", jobId);
        payload.put("switchId", context.get("switch_id"));
        payload.put("switchPortId", context.get("switch_port_id"));
        payload.put("profile", context.get("vendor_profile"));
        payload.put("resultStatus", parsed.resultStatus());
        payload.put("pairs", parsed.pairs());
        return payload;
    }

    private String interfaceName(Map<String, Object> context) {
        String ifName = text(context.get("if_name"));
        return ifName == null ? text(context.get("port_no")) : ifName;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("VCT 结果序列化失败", error);
        }
    }

    private String truncate(String value) {
        if (value == null || value.length() <= maxOutputChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, Math.max(maxOutputChars, 1));
    }

    private int integer(Object value) {
        return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
    }

    private String text(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }

    private String safeMessage(Throwable error) {
        String value = error.getMessage();
        String normalized = value == null || value.isBlank() ? "VCT SSH 执行失败" : value.replaceAll("[\\r\\n]+", " ").trim();
        return normalized.length() <= 1000 ? normalized : normalized.substring(0, 1000);
    }
}
