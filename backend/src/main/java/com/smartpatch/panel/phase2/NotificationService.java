package com.smartpatch.panel.phase2;

import com.smartpatch.panel.common.FailureDetails;
import jakarta.mail.internet.MimeMessage;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class NotificationService {

    private final JdbcTemplate jdbcTemplate;

    public void notifyActiveUsers(String eventType, String title, String content, Long alertId) {
        List<Map<String, Object>> users = jdbcTemplate.queryForList(
            "select id, email from app_user where active = true and email is not null and email <> ''"
        );
        for (Map<String, Object> user : users) {
            String email = String.valueOf(user.get("email"));
            Long userId = ((Number) user.get("id")).longValue();
            queueAndTrySend(eventType, userId, email, title, content, alertId);
        }
    }

    public Map<String, Object> sendTest(long configurationId, String email, String operator) {
        var configs = jdbcTemplate.queryForList("select * from notification_configs where id = ?", configurationId);
        if (configs.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "SMTP 配置不存在");
        }
        return sendAndRecord("SMTP_TEST", null, email, "SPP SMTP 连接测试", "这是一封由系统管理员发起的 SMTP 测试邮件。",
            operator, null, configs.get(0), true);
    }

    private void queueAndTrySend(String eventType, Long userId, String email, String title, String content, Long alertId) {
        var configs = jdbcTemplate.queryForList("select * from notification_configs where config_key = 'default-mail'");
        sendAndRecord(eventType, userId, email, title, content, null, alertId, configs.stream().findFirst().orElse(Map.of()), false);
    }

    private Map<String, Object> sendAndRecord(String eventType, Long userId, String email, String title, String content,
                                              String operator, Long alertId, Map<String, Object> config, boolean test) {
        Long eventId = jdbcTemplate.queryForObject("""
            insert into notification_events(event_type, target_user_id, target_email, title, content, status, issued_by, alert_id)
            values (?, ?, ?, ?, ?, 'pending', ?, ?) returning id
            """, Long.class, eventType, userId, email, title, content, operator, alertId);
        String status = "success";
        String error = null;
        try {
            if (test || Boolean.TRUE.equals(config.get("enabled"))) {
                send(config, email, title, content);
            } else {
                status = "skipped";
                error = "邮件配置未启用";
            }
        } catch (Exception failure) {
            status = "failed";
            error = smtpError(failure);
            log.warn("SMTP failed eventId={} eventType={} alertId={} configId={} reason={} exception={}",
                eventId, eventType, alertId, config.get("id"), error, FailureDetails.describe(failure));
        }
        jdbcTemplate.update("""
            update notification_events set status = ?, error_message = ?,
                sent_at = case when ? = 'success' then now() else null end, updated_at = now() where id = ?
            """, status, error, status, eventId);
        return jdbcTemplate.queryForMap("select id, status, error_message, sent_at, created_at from notification_events where id = ?", eventId);
    }

    private String smtpError(Exception error) {
        if (error instanceof org.springframework.mail.MailAuthenticationException) return "SMTP 身份验证失败";
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof javax.net.ssl.SSLException) return "SMTP TLS 握手或证书校验失败";
            if (cause instanceof java.net.SocketTimeoutException) return "SMTP 连接或发送超时";
            if (cause instanceof java.net.ConnectException || cause instanceof java.net.UnknownHostException) return "无法连接 SMTP 主机";
            if (cause instanceof org.eclipse.angus.mail.smtp.SMTPAddressFailedException smtp) {
                return "SMTP 拒绝收件地址（" + smtp.getReturnCode() + "）";
            }
            if (cause instanceof org.eclipse.angus.mail.smtp.SMTPSendFailedException smtp) {
                return "SMTP 拒绝邮件（" + smtp.getReturnCode() + "）";
            }
            cause = cause.getCause();
        }
        return "SMTP 未接受邮件，请核对配置和服务器响应";
    }

    private void send(Map<String, Object> config, String email, String title, String content) throws Exception {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(String.valueOf(config.get("smtp_host")));
        sender.setPort(((Number) config.get("smtp_port")).intValue());
        if (StringUtils.hasText((String) config.get("smtp_username"))) {
            sender.setUsername((String) config.get("smtp_username"));
            sender.setPassword((String) config.get("smtp_password"));
            sender.getJavaMailProperties().put("mail.smtp.auth", "true");
        }
        String mode = String.valueOf(config.getOrDefault("smtp_security", "STARTTLS_OPTIONAL"));
        var properties = sender.getJavaMailProperties();
        properties.put("mail.smtp.starttls.enable", String.valueOf(mode.startsWith("STARTTLS")));
        properties.put("mail.smtp.starttls.required", String.valueOf("STARTTLS".equals(mode)));
        properties.put("mail.smtp.ssl.enable", String.valueOf("TLS".equals(mode)));
        properties.put("mail.smtp.ssl.checkserveridentity", "true");
        properties.put("mail.smtp.connectiontimeout", "4000");
        properties.put("mail.smtp.timeout", "4000");
        properties.put("mail.smtp.writetimeout", "4000");

        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
        helper.setFrom(StringUtils.hasText((String) config.get("from_address")) ? (String) config.get("from_address") : "smart-patch-panel@localhost");
        helper.setTo(email);
        helper.setSubject(title);
        helper.setText(content, false);
        sender.send(message);
    }
}
