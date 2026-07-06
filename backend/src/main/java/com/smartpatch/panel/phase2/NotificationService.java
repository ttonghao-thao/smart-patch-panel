package com.smartpatch.panel.phase2;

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
public class NotificationService {

    private final JdbcTemplate jdbcTemplate;

    public void notifyActiveUsers(String eventType, String title, String content) {
        List<Map<String, Object>> users = jdbcTemplate.queryForList(
            "select id, email from app_user where active = true and email is not null and email <> ''"
        );
        for (Map<String, Object> user : users) {
            String email = String.valueOf(user.get("email"));
            Long userId = ((Number) user.get("id")).longValue();
            queueAndTrySend(eventType, userId, email, title, content);
        }
    }

    private void queueAndTrySend(String eventType, Long userId, String email, String title, String content) {
        Long eventId = ((Number) jdbcTemplate.queryForMap(
            """
                insert into notification_events(event_type, target_user_id, target_email, title, content, status)
                values (?, ?, ?, ?, ?, 'pending')
                returning id
                """,
            eventType,
            userId,
            email,
            title,
            content
        ).get("id")).longValue();
        try {
            Map<String, Object> config = jdbcTemplate.queryForMap("select * from notification_configs where config_key = 'default-mail'");
            if (!Boolean.TRUE.equals(config.get("enabled"))) {
                jdbcTemplate.update("update notification_events set status = 'skipped', error_message = 'mail disabled', updated_at = now() where id = ?", eventId);
                return;
            }
            send(config, email, title, content);
            jdbcTemplate.update("update notification_events set status = 'success', updated_at = now() where id = ?", eventId);
        } catch (Exception ex) {
            jdbcTemplate.update(
                "update notification_events set status = 'failed', error_message = ?, updated_at = now() where id = ?",
                ex.getMessage(),
                eventId
            );
        }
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
        sender.getJavaMailProperties().put("mail.smtp.starttls.enable", "true");

        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
        helper.setFrom(StringUtils.hasText((String) config.get("from_address")) ? (String) config.get("from_address") : "smart-patch-panel@localhost");
        helper.setTo(email);
        helper.setSubject(title);
        helper.setText(content, false);
        sender.send(message);
    }
}
