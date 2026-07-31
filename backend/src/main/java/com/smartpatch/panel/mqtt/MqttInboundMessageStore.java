package com.smartpatch.panel.mqtt;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MqttInboundMessageStore {

    private static final int ERROR_LIMIT = 2000;

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long capture(String topic, String rawPayload, int qos, boolean retained, boolean duplicate) {
        Long id = jdbcTemplate.queryForObject(
            """
                insert into mqtt_inbound_inbox(topic, raw_payload, qos, retained, duplicate_message)
                values (?, ?, ?, ?, ?)
                returning id
                """,
            Long.class,
            topic,
            rawPayload,
            qos,
            retained,
            duplicate
        );
        if (id == null) {
            throw new IllegalStateException("Failed to capture MQTT inbound message");
        }
        return id;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markProcessed(long id, Map<String, Object> result) {
        jdbcTemplate.update(
            """
                update mqtt_inbound_inbox
                set customer_id = ?, dtu_code = ?, msg_id = ?, message_type = ?,
                    processing_status = ?, last_error = null, processed_at = now(), updated_at = now()
                where id = ?
                """,
            value(result, "customerId"),
            value(result, "dtuId"),
            value(result, "msgId"),
            value(result, "kind"),
            Boolean.TRUE.equals(result.get("duplicate")) ? "DUPLICATE" : "PROCESSED",
            id
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markWaiting(long id, UnknownDtuException error) {
        jdbcTemplate.update(
            """
                update mqtt_inbound_inbox
                set customer_id = ?, dtu_code = ?, processing_status = 'WAITING_DTU',
                    last_error = ?, updated_at = now()
                where id = ?
                """,
            error.customerId(),
            error.dtuId(),
            truncate(error.getMessage()),
            id
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(long id, RuntimeException error) {
        jdbcTemplate.update(
            """
                update mqtt_inbound_inbox
                set processing_status = 'FAILED', last_error = ?, processed_at = now(), updated_at = now()
                where id = ?
                """,
            truncate(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()),
            id
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markRetrying(long id) {
        jdbcTemplate.update(
            """
                update mqtt_inbound_inbox
                set processing_status = 'RETRYING', retry_count = retry_count + 1, updated_at = now()
                where id = ?
                """,
            id
        );
    }

    public List<PendingMessage> findWaiting(String customerId, String dtuId, int limit) {
        return jdbcTemplate.query(
            """
                select id, topic, raw_payload, qos, retained, duplicate_message
                from mqtt_inbound_inbox
                where processing_status = 'WAITING_DTU'
                  and customer_id = ?
                  and dtu_code = ?
                order by received_at asc, id asc
                limit ?
                """,
            (rs, rowNum) -> new PendingMessage(
                rs.getLong("id"),
                rs.getString("topic"),
                rs.getString("raw_payload"),
                rs.getInt("qos"),
                rs.getBoolean("retained"),
                rs.getBoolean("duplicate_message")
            ),
            customerId,
            dtuId,
            limit
        );
    }

    private String value(Map<String, Object> result, String key) {
        Object value = result.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String truncate(String message) {
        return message.length() <= ERROR_LIMIT ? message : message.substring(0, ERROR_LIMIT);
    }

    public record PendingMessage(
        long id,
        String topic,
        String rawPayload,
        int qos,
        boolean retained,
        boolean duplicate
    ) {
    }
}
