package com.smartpatch.panel.service.vct;

import com.smartpatch.panel.common.FailureDetails;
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
        try {
            execute(event.jobId());
        } catch (RuntimeException error) {
            log.error("VCT worker failed jobId={} exception={}", event.jobId(), FailureDetails.describe(error));
            throw error;
        }
    }

    public void execute(Long jobId) {
        int claimed = jdbcTemplate.update(
            "update nms_vct_jobs set status = 'RUNNING', started_at = now(), updated_at = now() where id = ? and status = 'PENDING'",
            jobId
        );
        if (claimed == 0) {
            return;
        }

        Map<String, Object> context = Map.of();
        SwitchCliClient.Target target = null;
        String stage = "VCT 执行前读取目标失败，请检查后台服务日志";
        try {
            try {
                context = loadContext(jobId);
            } catch (org.springframework.dao.EmptyResultDataAccessException missing) {
                stage = "目标绑定、接口、设备地址或 CLI 配置已变更，请重新确认后发起检测";
                throw missing;
            }
            stage = "VCT 厂商适配器或 CLI 接口名称无效，请核对目标端口配置";
            VctVendorProfile profile = VctVendorProfile.parse(text(context.get("vendor_profile")));
            var commands = profile.vctCommands(interfaceName(context));
            stage = "CLI 凭据读取失败，请核对服务端 VCT 加密密钥与已保存密码";
            target = new SwitchCliClient.Target(
                text(context.get("mgmt_ip")),
                integer(context.get("ssh_port")),
                text(context.get("username")),
                credentialCipher.decrypt(text(context.get("encrypted_password"))),
                text(context.get("host_key_fingerprint")),
                integer(context.get("connect_timeout_seconds")),
                integer(context.get("command_timeout_seconds")), text(context.get("protocol"))
            );
            stage = "VCT CLI 调用失败，请查看后端日志";
            String rawOutput = cliClient.execute(target, commands);
            stage = "VCT CLI 回显解析失败，请检查厂商适配器与设备回显";
            VctParsedResult parsed = resultParser.parse(rawOutput);
            if (!"NORMAL".equals(parsed.resultStatus())) {
                log.warn("VCT result jobId={} {} result={} reason={} outputChars={} pairs={} faultDistanceMeters={}",
                    jobId, targetDetails(context), parsed.resultStatus(), parsed.message(),
                    rawOutput == null ? 0 : rawOutput.length(), parsed.pairs().size(), parsed.faultDistanceMeters());
            }
            stage = "VCT 结果保存失败，请检查后台服务日志和交换机状态后再决定是否重测";
            complete(jobId, context, parsed, truncate(redact(rawOutput, target.password())));
        } catch (RuntimeException error) {
            String reason = error instanceof SwitchCliClient.ExecutionFailure failure ? failure.getMessage() : stage;
            log.warn("VCT execution failed jobId={} {} reason={} exception={}", jobId, targetDetails(context),
                FailureDetails.field(reason), FailureDetails.describe(error));
            String output = error instanceof SwitchCliClient.ExecutionFailure failure ? failure.output() : null;
            fail(jobId, reason, target == null || output == null ? null : truncate(redact(output, target.password())));
        }
    }

    private String targetDetails(Map<String, Object> context) {
        return "switchId=" + context.get("switch_id") + " switchPortId=" + context.get("switch_port_id")
            + " interface=" + FailureDetails.field(interfaceName(context))
            + " ip=" + FailureDetails.field(context.get("mgmt_ip")) + " port=" + context.get("ssh_port")
            + " protocol=" + context.get("protocol") + " profile=" + context.get("vendor_profile")
            + " connectTimeoutSeconds=" + context.get("connect_timeout_seconds")
            + " commandTimeoutSeconds=" + context.get("command_timeout_seconds");
    }

    private Map<String, Object> loadContext(Long jobId) {
        return jdbcTemplate.queryForMap(
            """
            select j.id as job_id, j.switch_id, j.switch_port_id, j.trigger_type,
                   j.trigger_alert_id, j.trigger_work_order_id, j.requested_by,
                   sw.customer_id, sw.switch_code, sw.switch_name, sw.mgmt_ip,
                   sp.if_name, sp.if_descr, sp.port_no, sp.port_type,
                   j.execution_mode, cfg.protocol, cfg.vendor_profile, cfg.ssh_port, cfg.username, cfg.encrypted_password,
                   cfg.host_key_fingerprint, cfg.connect_timeout_seconds, cfg.command_timeout_seconds
            from nms_vct_jobs j
            join nms_switches sw on sw.id = j.switch_id
            join nms_switch_ports sp on sp.id = j.switch_port_id and sp.switch_id = j.switch_id
            join nms_switch_cli_configs cfg on cfg.switch_id = j.switch_id and cfg.enabled = true
            join ports port on port.id = j.device_port_id and port.device_id = sw.device_id
            join devices device on device.id = port.device_id and device.status = 'ACTIVE'
            where j.id = ? and j.status = 'RUNNING'
              and sp.status <> 'STALE' and sp.device_port_id = port.id
              and sp.physical_interface and sp.medium_type = 'COPPER'
              and btrim(coalesce(sp.if_name, sp.port_no)) = j.target_if_name
              and sw.online_status = 'ONLINE' and sw.mgmt_ip = j.target_mgmt_ip
              and sp.last_poll_time = sw.last_successful_poll_at
              and sw.last_successful_poll_at > now() - interval '30 minutes'
              and cfg.protocol || '_CLI' = j.execution_mode and cfg.ssh_port = j.target_cli_port
              and cfg.host_key_fingerprint is not distinct from j.target_fingerprint and cfg.vendor_profile = j.command_profile
              and cfg.last_test_status is distinct from 'FAILED'
            """,
            jobId
        );
    }

    private void complete(Long jobId, Map<String, Object> context, VctParsedResult parsed, String rawOutput) {
        String jobStatus = switch (parsed.resultStatus()) {
            case "FAILED" -> "FAILED";
            case "IN_PROGRESS" -> "UNKNOWN";
            default -> "COMPLETED";
        };
        String errorMessage = "COMPLETED".equals(jobStatus) ? null : parsed.message();
        Map<String, Object> resultPayload = new LinkedHashMap<>();
        resultPayload.put("source", context.get("execution_mode"));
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
            healthService.markSuccess("VCT_WORKER", "VCT CLI 线缆检测", Map.of("jobId", jobId, "result", parsed.resultStatus()));
        } else {
            healthService.markFailure("VCT_WORKER", "VCT CLI 线缆检测",
                new IllegalStateException(errorMessage), Map.of("jobId", jobId));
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

    private void fail(Long jobId, String message, String output) {
        Map<String, Object> job = jdbcTemplate.queryForMap(
            """
            select execution_mode, switch_id, switch_port_id, trigger_type, trigger_alert_id,
                   trigger_work_order_id, requested_by
            from nms_vct_jobs where id = ?
            """,
            jobId
        );
        Map<String, Object> rawResult = Map.of("source", job.get("execution_mode"), "resultStatus", "FAILED", "message", message);
        Map<String, Object> recordResult = new LinkedHashMap<>(rawResult);
        if (output != null) recordResult.put("rawOutput", output);
        Boolean recorded = new TransactionTemplate(transactionManager).execute(status -> {
            if (jdbcTemplate.update(
                """
                update nms_vct_jobs
                set status = 'FAILED', error_message = ?, message = ?, result_json = ?::jsonb,
                    finished_at = now(), updated_at = now()
                where id = ? and status = 'RUNNING'
                """,
                message, message, toJson(rawResult), jobId
            ) != 1) {
                return false;
            }
            jdbcTemplate.update(
                """
                insert into nms_vct_test_records(
                    switch_id, switch_port_id, job_id, trigger_type, trigger_alert_id,
                    trigger_work_order_id, raw_result, result_status, test_status,
                    error_message, tested_by, test_time
                ) values (?, ?, ?, ?, ?, ?, ?::jsonb, 'FAILED', 'FAILED', ?, ?, now())
                """,
                job.get("switch_id"), job.get("switch_port_id"), jobId, job.get("trigger_type"),
                job.get("trigger_alert_id"), job.get("trigger_work_order_id"), toJson(recordResult),
                message, job.get("requested_by")
            );
            return true;
        });
        if (!Boolean.TRUE.equals(recorded)) {
            return;
        }
        healthService.markFailure(
            "VCT_WORKER",
            "VCT CLI 线缆检测",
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

    private String redact(String value, String password) {
        if (value == null) {
            return "";
        }
        String sanitized = password == null || password.isEmpty() ? value : value.replace(password, "[已脱敏]");
        return sanitized.replaceAll("(?im)(password|passphrase|community|secret)([\\s:=]+)[^\\r\\n]+", "$1$2[已脱敏]");
    }

}
