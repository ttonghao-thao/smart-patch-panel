package com.smartpatch.panel.mqtt;

import com.smartpatch.panel.common.FailureDetails;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class MqttDiscoveryTracker {

    public static final int RESPONSE_TIMEOUT_SECONDS = 5;

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void begin(String requestId, String customerId, String topic) {
        jdbcTemplate.update(
            """
                insert into mqtt_discovery_requests(request_id, topic, customer_id, status, expires_at)
                values (?, ?, nullif(?::varchar, ''), 'PUBLISHING', ?)
                """,
            requestId,
            topic,
            customerId,
            Timestamp.from(Instant.now().plus(RESPONSE_TIMEOUT_SECONDS, ChronoUnit.SECONDS))
        );
    }

    @Transactional
    public void markPublished(String requestId) {
        jdbcTemplate.update(
            """
                update mqtt_discovery_requests
                set status = case when status = 'PUBLISHING' then 'PUBLISHED' else status end,
                    published_at = now(), updated_at = now()
                where request_id = ?
                """,
            requestId
        );
    }

    @Transactional
    public void markFailed(String requestId, RuntimeException error) {
        log.warn("MQTT discovery failed requestId={} exception={}", FailureDetails.field(requestId), FailureDetails.describe(error));
        String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        jdbcTemplate.update(
            """
                update mqtt_discovery_requests
                set status = 'FAILED', error_message = ?, updated_at = now()
                where request_id = ?
                """,
            message.length() <= 1000 ? message : message.substring(0, 1000),
            requestId
        );
    }

    @Transactional
    public void recordResponse(String requestId, String customerId, String dtuId, String registerMsgId) {
        int inserted = jdbcTemplate.update(
            """
                insert into mqtt_discovery_responses(request_id, customer_id, dtu_code, register_msg_id)
                select ?, ?, ?, ?
                where exists (select 1 from mqtt_discovery_requests where request_id = ?)
                on conflict (request_id, customer_id, dtu_code) do update set
                    register_msg_id = excluded.register_msg_id,
                    responded_at = now(),
                    updated_at = now()
                """,
            requestId,
            customerId,
            dtuId,
            registerMsgId,
            requestId
        );
        if (inserted > 0) {
            jdbcTemplate.update(
                """
                    update mqtt_discovery_requests
                    set status = 'RESPONDED',
                        response_count = (
                            select count(*) from mqtt_discovery_responses where request_id = ?
                        ),
                        last_response_at = now(),
                        updated_at = now()
                    where request_id = ?
                    """,
                requestId,
                requestId
            );
        }
    }

    public Map<String, Object> status(String requestId) {
        try {
            Map<String, Object> request = jdbcTemplate.queryForMap(
                """
                    select request_id,
                           topic,
                           customer_id,
                           case
                               when status = 'FAILED' then 'FAILED'
                               when response_count > 0 then 'RESPONDED'
                               when expires_at <= now() then 'TIMED_OUT'
                               else status
                           end as effective_status,
                           response_count,
                           published_at,
                           expires_at,
                           last_response_at,
                           error_message
                    from mqtt_discovery_requests
                    where request_id = ?
                    """,
                requestId
            );
            List<Map<String, Object>> responses = jdbcTemplate.queryForList(
                """
                    select customer_id, dtu_code, register_msg_id, responded_at
                    from mqtt_discovery_responses
                    where request_id = ?
                    order by responded_at asc, id asc
                    """,
                requestId
            );
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("requestId", request.get("request_id"));
            result.put("topic", request.get("topic"));
            result.put("customerId", request.get("customer_id") == null ? "" : request.get("customer_id"));
            result.put("status", request.get("effective_status"));
            result.put("responseCount", request.get("response_count"));
            result.put("publishedAt", request.get("published_at"));
            result.put("expiresAt", request.get("expires_at"));
            result.put("lastResponseAt", request.get("last_response_at"));
            result.put("errorMessage", request.get("error_message"));
            result.put("responses", responses);
            return result;
        } catch (EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 发现请求不存在");
        }
    }
}
