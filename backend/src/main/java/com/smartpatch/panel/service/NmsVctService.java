package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.vct.SwitchCliClient;
import com.smartpatch.panel.service.vct.VctCredentialCipher;
import com.smartpatch.panel.service.vct.VctJobRequested;
import com.smartpatch.panel.service.vct.VctResultParser;
import com.smartpatch.panel.service.vct.VctVendorProfile;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class NmsVctService {

    private final JdbcTemplate jdbcTemplate;
    private final VctCredentialCipher credentialCipher;
    private final SwitchCliClient cliClient;
    private final ApplicationEventPublisher eventPublisher;
    private final NmsOperationAuditService auditService;

    public Map<String, Object> options() {
        List<Map<String, Object>> switches = jdbcTemplate.queryForList(
            """
            select sw.id, sw.switch_code, sw.switch_name, sw.mgmt_ip, sw.vendor, sw.model,
                   sw.online_status, sw.last_poll_time,
                   cfg.vendor_profile, cfg.enabled as cli_enabled,
                   (cfg.switch_id is not null) as cli_configured,
                   cfg.protocol, cfg.last_test_status, cfg.last_test_message, cfg.last_tested_at,
                   count(port.id) as port_count,
                   count(sp.id) filter (
                     where sp.physical_interface = true
                       and sp.medium_type = 'COPPER'
                       and nullif(trim(coalesce(sp.if_name, sp.port_no)), '') is not null
                   ) as ready_port_count
            from nms_switches sw
            left join nms_switch_cli_configs cfg on cfg.switch_id = sw.id
            left join ports port on port.device_id = sw.device_id
            left join nms_switch_ports sp
              on sp.switch_id = sw.id and sp.device_port_id = port.id and sp.status <> 'STALE'
            group by sw.id, cfg.switch_id, cfg.vendor_profile, cfg.enabled,
                     cfg.protocol, cfg.last_test_status, cfg.last_test_message, cfg.last_tested_at
            order by sw.switch_name, sw.switch_code
            """
        );
        List<Map<String, Object>> ports = jdbcTemplate.queryForList(
            """
            select port.id, port.id as device_port_id, sw.id as switch_id,
                   port.port_id, port.port_name, port.port_type as asset_port_type,
                   sp.id as switch_port_id, sp.if_index, sp.if_name, sp.if_descr, sp.port_no,
                   sp.port_type, sp.admin_status, sp.oper_status, sp.speed_mbps,
                   sp.last_poll_time, sp.binding_method, sp.medium_type, sp.physical_interface,
                   (sp.id is not null and sp.physical_interface = true
                     and sp.medium_type = 'COPPER'
                     and nullif(trim(coalesce(sp.if_name, sp.port_no)), '') is not null) as vct_ready,
                   case when sp.id is null then '未采集或未唯一绑定'
                        when sp.physical_interface is not true then '不是物理接口'
                        when sp.medium_type <> 'COPPER' then '不是已确认电口'
                        when nullif(trim(coalesce(sp.if_name, sp.port_no)), '') is null then '缺少接口名称'
                        else null end as unavailable_reason
            from nms_switches sw
            join ports port on port.device_id = sw.device_id
            left join nms_switch_ports sp
              on sp.switch_id = sw.id and sp.device_port_id = port.id and sp.status <> 'STALE'
            order by sw.switch_name, port.port_id, port.id
            """
        );
        var result = new LinkedHashMap<>(capabilities());
        result.put("switches", switches);
        result.put("ports", ports);
        return result;
    }

    public Map<String, Object> capabilities() {
        List<Map<String, Object>> profiles = java.util.Arrays.stream(VctVendorProfile.values())
            .map(profile -> Map.<String, Object>of("value", profile.name(), "label", profile.displayName()))
            .toList();
        return Map.of("profiles", profiles, "credentialEncryptionConfigured", credentialCipher.isConfigured());
    }

    public Map<String, Object> readiness(Long switchId) {
        loadSwitch(switchId);
        var state = jdbcTemplate.queryForMap("""
            select sw.online_status, sw.last_poll_diagnostic,
                   (cfg.switch_id is not null) as configured, coalesce(cfg.enabled, false) as enabled,
                   cfg.protocol, cfg.last_test_status, cfg.last_test_message, cfg.last_tested_at
            from nms_switches sw left join nms_switch_cli_configs cfg on cfg.switch_id = sw.id where sw.id = ?
            """, switchId);
        state.put("credentialEncryptionConfigured", credentialCipher.isConfigured());
        return state;
    }

    public Map<String, Object> cliConfig(Long switchId) {
        loadSwitch(switchId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            select switch_id, protocol, vendor_profile, ssh_port, username, host_key_fingerprint,
                   connect_timeout_seconds, command_timeout_seconds, enabled,
                   last_test_status, last_test_message, last_tested_at,
                   (encrypted_password is not null and btrim(encrypted_password) <> '') as password_configured,
                   updated_by, updated_at
            from nms_switch_cli_configs where switch_id = ?
            """,
            switchId
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("switchId", switchId);
        result.put("configured", !rows.isEmpty());
        result.put("credentialEncryptionConfigured", credentialCipher.isConfigured());
        if (!rows.isEmpty()) {
            result.putAll(rows.get(0));
        }
        return result;
    }

    @Transactional
    public Map<String, Object> saveCliConfig(Long switchId, Map<String, Object> payload, String operator) {
        loadSwitch(switchId);
        VctVendorProfile profile = VctVendorProfile.parse(text(payload.get("vendorProfile")));
        String protocol = text(payload.getOrDefault("protocol", "SSH"));
        boolean telnet = "TELNET".equals(protocol);
        if (!telnet && !"SSH".equals(protocol)) throw badRequest("请选择 SSH 或 Telnet");
        int sshPort = boundedInt(payload.get("sshPort"), telnet ? 23 : 22, 1, 65535, "CLI 端口");
        int connectTimeout = boundedInt(payload.get("connectTimeoutSeconds"), 10, 3, 60, "连接超时");
        int commandTimeout = boundedInt(payload.get("commandTimeoutSeconds"), 45, 10, 180, "命令超时");
        String username = requiredText(payload.get("username"), "CLI 用户名");
        String fingerprint = telnet ? null : validateFingerprint(requiredText(payload.get("hostKeyFingerprint"), "SSH 主机指纹"));
        boolean enabled = payload.get("enabled") == null || Boolean.parseBoolean(String.valueOf(payload.get("enabled")));

        String encryptedPassword = existingEncryptedPassword(switchId, protocol);
        String password = text(payload.get("password"));
        if (telnet && (username.chars().anyMatch(Character::isISOControl)
            || (password != null && password.chars().anyMatch(Character::isISOControl)))) {
            throw badRequest("Telnet 凭据不允许控制字符");
        }
        if (password != null) {
            if (!credentialCipher.isConfigured()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "服务端未配置 VCT 凭据加密，无法保存 CLI 密码");
            }
            try {
                encryptedPassword = credentialCipher.encrypt(password);
            } catch (IllegalStateException failure) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "CLI 密码加密失败，请检查后端加密配置", failure);
            }
        }
        if (encryptedPassword == null) {
            throw badRequest("首次配置或切换协议必须填写 CLI 密码");
        }

        jdbcTemplate.update(
            """
            insert into nms_switch_cli_configs(
                switch_id, vendor_profile, ssh_port, username, encrypted_password,
                host_key_fingerprint, connect_timeout_seconds, command_timeout_seconds,
                enabled, created_by, updated_by, protocol
            ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict (switch_id) do update set
                vendor_profile = excluded.vendor_profile,
                protocol = excluded.protocol,
                ssh_port = excluded.ssh_port,
                username = excluded.username,
                encrypted_password = excluded.encrypted_password,
                host_key_fingerprint = excluded.host_key_fingerprint,
                connect_timeout_seconds = excluded.connect_timeout_seconds,
                command_timeout_seconds = excluded.command_timeout_seconds,
                enabled = excluded.enabled,
                last_test_status = 'NOT_TESTED',
                last_test_message = null,
                last_tested_at = null,
                updated_by = excluded.updated_by,
                updated_at = now()
            """,
            switchId, profile.name(), sshPort, username, encryptedPassword, fingerprint,
            connectTimeout, commandTimeout, enabled, operator, operator, protocol
        );
        auditService.log(
            operator,
            "VCT_CLI_CONFIG_UPDATE",
            "SWITCH",
            switchId,
            Map.of("vendorProfile", profile.name(), "protocol", protocol, "sshPort", sshPort, "username", username, "enabled", enabled),
            "SUCCESS",
            "VCT CLI 配置已更新"
        );
        return cliConfig(switchId);
    }

    public Map<String, Object> probeHostKey(Long switchId, Map<String, Object> payload) {
        Map<String, Object> target = loadSwitch(switchId);
        int port = boundedInt(payload.get("sshPort"), 22, 1, 65535, "SSH 端口");
        int timeout = boundedInt(payload.get("connectTimeoutSeconds"), 10, 3, 60, "连接超时");
        String fingerprint;
        try {
            fingerprint = cliClient.probeHostKey(text(target.get("mgmt_ip")), port, timeout);
        } catch (SwitchCliClient.ExecutionFailure failure) {
            log.warn("VCT SSH host key probe failed switchId={} ip={} sshPort={} message={} exception={}",
                switchId, FailureDetails.field(target.get("mgmt_ip")), port, failure.getMessage(), FailureDetails.describe(failure));
            throw new SshOperationFailure(failure.getMessage(), failure);
        }
        return Map.of(
            "switchId", switchId,
            "mgmtIp", target.get("mgmt_ip"),
            "sshPort", port,
            "hostKeyFingerprint", fingerprint,
            "verificationRequired", true
        );
    }

    public Map<String, Object> testCliConfig(Long switchId, String operator) {
        Map<String, Object> config = loadEnabledConfig(switchId);
        VctVendorProfile profile = VctVendorProfile.parse(text(config.get("vendor_profile")));
        String protocol = String.valueOf(config.getOrDefault("protocol", "SSH"));
        String failureMessage = protocol + " 凭据读取失败，请核对服务端 VCT 加密密钥与已保存密码";
        try {
            SwitchCliClient.Target sshTarget = target(config);
            failureMessage = protocol + " 连接测试失败，请查看后端日志";
            String output = cliClient.execute(sshTarget, profile.connectionTestCommands());
            if (!StringUtils.hasText(output)) {
                failureMessage = protocol + " 已连接，但交换机未返回 CLI 输出";
                throw new IllegalStateException(failureMessage);
            }
            if (VctResultParser.commandRejected(output)) {
                failureMessage = protocol + " 已登录，但交换机拒绝或无法识别只读 CLI 命令，请核对账号权限和厂商适配器";
                throw new IllegalStateException(failureMessage);
            }
        } catch (RuntimeException error) {
            String message = error instanceof SwitchCliClient.ExecutionFailure failure ? failure.getMessage() : failureMessage;
            log.warn("VCT CLI connection test failed switchId={} profile={} protocol={} ip={} port={} message={} exception={}",
                switchId, profile, protocol, FailureDetails.field(config.get("mgmt_ip")), config.get("ssh_port"),
                message, FailureDetails.describe(error));
            updateTestStatus(switchId, "FAILED", message);
            auditService.log(
                operator, "VCT_CLI_CONNECTION_TEST", "SWITCH", switchId,
                Map.of("vendorProfile", profile.name()), "FAILED", message
            );
            throw new SshOperationFailure(message, error);
        }
        String message = protocol + " 登录及只读版本命令验证成功";
        updateTestStatus(switchId, "SUCCESS", message);
        auditService.log(
            operator, "VCT_CLI_CONNECTION_TEST", "SWITCH", switchId,
            Map.of("vendorProfile", profile.name()), "SUCCESS", "VCT " + protocol + " 连接测试成功"
        );
        return Map.of("status", "SUCCESS", "message", message);
    }

    public static final class SshOperationFailure extends ResponseStatusException {

        private SshOperationFailure(String message, Throwable cause) {
            super(HttpStatus.BAD_GATEWAY, message, cause);
        }
    }

    @Transactional
    public Map<String, Object> requestManualTest(Long switchPortId, String triggerType, String operator, boolean impactConfirmed) {
        return createJob(switchPortId, triggerType, null, operator, impactConfirmed);
    }

    @Transactional
    public Map<String, Object> requestManualTestForDevicePort(
        Long devicePortId,
        String triggerType,
        String operator,
        boolean impactConfirmed
    ) {
        if (!impactConfirmed) {
            throw badRequest("执行 VCT 前必须确认目标端口可能短暂中断");
        }
        Long switchPortId = resolveReadySwitchPort(devicePortId);
        return createJob(switchPortId, triggerType, null, operator, impactConfirmed);
    }

    @Transactional
    public Map<String, Object> requestFromAlert(
        Long alertId,
        Long switchPortId,
        String operator,
        boolean impactConfirmed
    ) {
        Boolean matches = jdbcTemplate.queryForObject("""
            select exists (
                select 1 from alerts a
                join nms_switch_ports sp on sp.id = ? and sp.device_port_id is not null and sp.status <> 'STALE'
                join nms_switches sw on sw.id = sp.switch_id
                where a.id = ? and (
                    (a.source_type = 'SWITCH_PORT' and a.source_id = sp.id)
                    or (a.source_type = 'DEVICE_PORT' and a.source_id = sp.device_port_id)
                    or (a.source_type = 'SWITCH' and a.source_id = sw.id)
                    or (a.source_type = 'PLANNED_LINK' and exists (
                        select 1 from planned_port_links link
                        where link.id = a.source_id and link.status = 'ACTIVE' and link.port_a_id = sp.device_port_id))
                    or (a.source_type = 'MAC_EVENT' and exists (
                        select 1 from nms_mac_events event
                        where event.id = a.source_id and event.device_port_id = sp.device_port_id and event.switch_id = sw.id))
                )
            )
            """, Boolean.class, switchPortId, alertId);
        if (!Boolean.TRUE.equals(matches)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "告警与目标端口没有可验证的关联");
        }
        return createJob(switchPortId, "ALARM_TRIGGERED", alertId, operator, impactConfirmed);
    }

    private Map<String, Object> createJob(
        Long switchPortId,
        String triggerType,
        Long triggerAlertId,
        String operator,
        boolean impactConfirmed
    ) {
        if (!impactConfirmed) {
            throw badRequest("执行 VCT 前必须确认目标端口可能短暂中断");
        }
        Map<String, Object> port = loadSwitchPort(switchPortId);
        Long switchId = number(port.get("switch_id"));
        Map<String, Object> config = loadEnabledConfig(switchId);
        rejectNonCopperPort(port);
        if ("FAILED".equals(config.get("last_test_status"))) {
            String reason = text(config.get("last_test_message"));
            throw new ResponseStatusException(HttpStatus.CONFLICT, reason == null
                ? "CLI 连接验证失败，请由管理员复核并重新测试" : reason);
        }
        String interfaceName = text(port.get("if_name"));
        if (interfaceName == null) {
            interfaceName = text(port.get("port_no"));
        }
        try {
            VctVendorProfile.parse(text(config.get("vendor_profile"))).vctCommands(interfaceName);
        } catch (IllegalArgumentException error) {
            throw badRequest("厂商适配器或 CLI 接口名称无效");
        }
        String normalizedTrigger = normalizeTrigger(triggerType);
        String jobNo = "VCT-" + System.currentTimeMillis() + "-" + switchPortId;
        Long jobId;
        try {
            jobId = jdbcTemplate.queryForObject(
                """
                insert into nms_vct_jobs(
                    job_no, switch_id, switch_port_id, trigger_type, trigger_alert_id, requested_by,
                    status, execution_mode, command_profile, requested_at, result_json, message,
                    device_port_id, target_if_name, target_mgmt_ip, target_fingerprint, target_cli_port
                ) values (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, now(), '{}'::jsonb, '等待 CLI 执行', ?, ?, ?, ?, ?)
                returning id
                """,
                Long.class,
                jobNo, switchId, switchPortId, normalizedTrigger, triggerAlertId, normalizeOperator(operator),
                config.getOrDefault("protocol", "SSH") + "_CLI", config.get("vendor_profile"), port.get("device_port_id"), interfaceName, port.get("mgmt_ip"),
                config.get("host_key_fingerprint"), config.get("ssh_port")
            );
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该交换机已有等待中或执行中的 VCT 任务", error);
        }
        eventPublisher.publishEvent(new VctJobRequested(jobId));
        auditService.log(
            normalizeOperator(operator), "VCT_TEST_REQUEST", "SWITCH_PORT", switchPortId,
            requestAuditPayload(jobId, switchId, normalizedTrigger, triggerAlertId),
            "PENDING", "VCT CLI 任务已创建"
        );
        return job(jobId);
    }

    private Map<String, Object> requestAuditPayload(
        Long jobId,
        Long switchId,
        String triggerType,
        Long triggerAlertId
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", jobId);
        payload.put("switchId", switchId);
        payload.put("triggerType", triggerType);
        payload.put("triggerAlertId", triggerAlertId);
        return payload;
    }

    private static final String HISTORY_SOURCE = """
        from nms_vct_jobs j
        left join nms_switches sw on sw.id = j.switch_id
        left join nms_switch_ports sp on sp.id = j.switch_port_id and sp.switch_id = j.switch_id
        left join ports port on port.id = j.device_port_id and port.device_id = sw.device_id
        left join work_orders work on work.id = j.trigger_work_order_id
        left join lateral (
            select result_status, test_status, pair_status_json, cable_length_m, fault_distance_m, tested_by, test_time, raw_result
            from nms_vct_test_records where job_id = j.id order by id desc limit 1
        ) r on true
        """;

    private static final String HISTORY_FIELDS = """
        j.id, j.id as job_id, j.job_no, j.status as job_status, j.trigger_type, j.trigger_alert_id,
        coalesce(work.id, (select linked.id from work_orders linked where linked.alert_id = j.trigger_alert_id)) as trigger_work_order_id,
        j.execution_mode, j.command_profile, j.requested_by, j.requested_at, j.started_at, j.finished_at, j.message, j.error_message,
        j.switch_id, sw.switch_code, sw.switch_name, coalesce(j.target_mgmt_ip, sw.mgmt_ip) as mgmt_ip,
        j.switch_port_id, port.id as device_port_id, port.port_name, sp.if_index,
        coalesce(j.target_if_name, sp.if_name) as if_name, sp.port_no,
        r.result_status, r.test_status, r.pair_status_json, r.cable_length_m, r.fault_distance_m, r.tested_by, r.test_time
        """;

    public Map<String, Object> history(Long switchId, Long switchPortId, String resultStatus, int current, int size) {
        return history(switchId, switchPortId, null, resultStatus, null, null, null, null, current, size);
    }

    public Map<String, Object> history(Long switchId, Long switchPortId, Long devicePortId, String resultStatus,
        String jobStatus, String triggerType, LocalDate from, LocalDate to, int current, int size) {
        var query = new OperationsQuery().equal("j.switch_id", switchId).equal("j.switch_port_id", switchPortId)
            .equal("port.id", devicePortId).equal("coalesce(r.result_status, j.status)", upper(resultStatus))
            .equal("j.status", upper(jobStatus)).equal("j.trigger_type", upper(triggerType)).dates("j.requested_at", from, to);
        var result = new LinkedHashMap<>(query.page(jdbcTemplate, HISTORY_FIELDS, HISTORY_SOURCE,
            "j.requested_at desc, j.id desc", current, size, 200));
        result.put("summary", jdbcTemplate.queryForMap("""
            select count(*) as total, count(*) filter (where j.status in ('PENDING', 'RUNNING')) as active,
                   count(*) filter (where j.status in ('FAILED', 'UNKNOWN')) as failed,
                   count(*) filter (where r.result_status = 'NORMAL') as normal,
                   count(*) filter (where r.result_status = 'FAULT') as fault
            """ + HISTORY_SOURCE + query.where(), query.arguments()));
        return result;
    }

    public Map<String, Object> history(Long switchPortId, int current, int size) {
        return history(null, switchPortId, null, current, size);
    }

    public Map<String, Object> job(Long jobId) {
        try {
            return jdbcTemplate.queryForMap("select j.status, " + HISTORY_FIELDS + HISTORY_SOURCE + " where j.id = ?", jobId);
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "VCT 任务不存在");
        }
    }

    public Map<String, Object> output(Long jobId) {
        job(jobId);
        List<String> rows = jdbcTemplate.queryForList("""
            select r.raw_result->>'rawOutput' from nms_vct_jobs j
            join nms_vct_test_records r on r.job_id = j.id
            where j.id = ? and j.target_if_name is not null order by r.id desc limit 1
            """, String.class, jobId);
        return Map.of("output", rows.isEmpty() || rows.get(0) == null ? "" : rows.get(0));
    }

    private String upper(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : null;
    }

    private Map<String, Object> loadSwitch(Long switchId) {
        try {
            return jdbcTemplate.queryForMap("select * from nms_switches where id = ?", switchId);
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交换机不存在");
        }
    }

    private Map<String, Object> loadSwitchPort(Long switchPortId) {
        try {
            return jdbcTemplate.queryForMap(
                """
                select sp.*, sw.mgmt_ip, cfg.vendor_profile
                from nms_switch_ports sp
                join nms_switches sw on sw.id = sp.switch_id
                left join nms_switch_cli_configs cfg on cfg.switch_id = sw.id and cfg.enabled = true
                join ports port on port.id = sp.device_port_id and port.device_id = sw.device_id
                join devices device on device.id = sw.device_id and device.status = 'ACTIVE'
                where sp.id = ? and sp.status <> 'STALE' and sw.online_status = 'ONLINE'
                  and sp.last_poll_time = sw.last_successful_poll_at
                  and sw.last_successful_poll_at > now() - interval '30 minutes'
                """,
                switchPortId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                "目标端口没有可用的 SNMP 绑定或最近 30 分钟有效采集，请核对设备状态、端口绑定并重新采集");
        }
    }

    private Long resolveReadySwitchPort(Long devicePortId) {
        List<Long> values = jdbcTemplate.queryForList(
            """
            select sp.id
            from ports port
            join devices device on device.id = port.device_id and device.device_type = 'SWITCH'
            join nms_switches sw on sw.device_id = device.id
            join nms_switch_ports sp
              on sp.switch_id = sw.id and sp.device_port_id = port.id and sp.status <> 'STALE'
            where port.id = ? and sp.physical_interface = true and sp.medium_type = 'COPPER'
              and nullif(trim(coalesce(sp.if_name, sp.port_no)), '') is not null
            """,
            Long.class,
            devicePortId
        );
        if (values.size() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该端口尚未采集、未唯一绑定或未确认是电口，不能执行 VCT");
        }
        return values.get(0);
    }

    private Map<String, Object> loadEnabledConfig(Long switchId) {
        if (!credentialCipher.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "未配置 APP_NMS_VCT_CREDENTIAL_KEY");
        }
        try {
            return jdbcTemplate.queryForMap(
                """
                select cfg.*, sw.mgmt_ip
                from nms_switch_cli_configs cfg
                join nms_switches sw on sw.id = cfg.switch_id
                where cfg.switch_id = ? and cfg.enabled = true
                """,
                switchId
            );
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该交换机尚未启用 VCT CLI 配置");
        }
    }

    private SwitchCliClient.Target target(Map<String, Object> config) {
        return new SwitchCliClient.Target(
            text(config.get("mgmt_ip")), integer(config.get("ssh_port")), text(config.get("username")),
            credentialCipher.decrypt(text(config.get("encrypted_password"))),
            text(config.get("host_key_fingerprint")), integer(config.get("connect_timeout_seconds")),
            integer(config.get("command_timeout_seconds")), text(config.getOrDefault("protocol", "SSH"))
        );
    }

    private void updateTestStatus(Long switchId, String status, String message) {
        jdbcTemplate.update(
            """
            update nms_switch_cli_configs
            set last_test_status = ?, last_test_message = ?, last_tested_at = now(), updated_at = now()
            where switch_id = ?
            """,
            status, message, switchId
        );
    }

    private String existingEncryptedPassword(Long switchId, String protocol) {
        List<String> values = jdbcTemplate.queryForList(
            "select encrypted_password from nms_switch_cli_configs where switch_id = ? and protocol = ?",
            String.class,
            switchId, protocol
        );
        return values.isEmpty() ? null : values.get(0);
    }

    private void rejectNonCopperPort(Map<String, Object> port) {
        String mediumType = text(port.get("medium_type"));
        if (!"COPPER".equalsIgnoreCase(mediumType) || !Boolean.TRUE.equals(port.get("physical_interface"))) {
            throw badRequest("VCT 仅支持已唯一绑定并确认的交换机电口");
        }
        if (!StringUtils.hasText(text(port.get("if_name"))) && !StringUtils.hasText(text(port.get("port_no")))) {
            throw badRequest("交换机端口缺少可用于 CLI 的接口名称");
        }
    }

    private String normalizeTrigger(String triggerType) {
        String value = text(triggerType);
        return value == null ? "MANUAL" : value.toUpperCase(Locale.ROOT);
    }

    private String normalizeOperator(String operator) {
        return StringUtils.hasText(operator) ? operator.trim() : "system";
    }

    private int boundedInt(Object value, int fallback, int min, int max, String label) {
        int parsed;
        try {
            parsed = value == null || String.valueOf(value).isBlank() ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw badRequest(label + "必须是整数");
        }
        if (parsed < min || parsed > max) {
            throw badRequest(label + "范围必须为 " + min + "～" + max);
        }
        return parsed;
    }

    private int integer(Object value) {
        return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : Long.valueOf(String.valueOf(value));
    }

    private String requiredText(Object value, String label) {
        String text = text(value);
        if (text == null) {
            throw badRequest(label + "不能为空");
        }
        return text;
    }

    private String validateFingerprint(String fingerprint) {
        if (!fingerprint.matches("^SHA256:[A-Za-z0-9+/]{43}=?$")) {
            throw badRequest("SSH 主机指纹必须是 SHA256: 开头的标准 SHA-256 指纹");
        }
        return fingerprint;
    }

    private String text(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }

    private String safeMessage(Throwable error) {
        String value = error.getMessage();
        String normalized = value == null || value.isBlank() ? "VCT SSH 连接失败" : value.replaceAll("[\\r\\n]+", " ").trim();
        return normalized.length() <= 1000 ? normalized : normalized.substring(0, 1000);
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
