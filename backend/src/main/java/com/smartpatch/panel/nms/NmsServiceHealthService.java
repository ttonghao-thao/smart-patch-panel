package com.smartpatch.panel.nms;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class NmsServiceHealthService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void markSuccess(String component, String displayName, Object detail) {
        jdbcTemplate.update(
            """
            insert into nms_service_health(component, display_name, status, last_success_at, success_count, last_error, detail_json, updated_at)
            values (?, ?, 'HEALTHY', now(), 1, null, ?::jsonb, now())
            on conflict (component) do update set
                display_name = excluded.display_name,
                status = 'HEALTHY',
                last_success_at = now(),
                success_count = nms_service_health.success_count + 1,
                last_error = null,
                detail_json = excluded.detail_json,
                updated_at = now()
            """,
            component,
            displayName,
            toJson(detail)
        );
    }

    public void markFailure(String component, String displayName, Throwable error, Object detail) {
        log.warn("SPP service degraded component={} exception={}", component, FailureDetails.describe(error));
        jdbcTemplate.update(
            """
            insert into nms_service_health(component, display_name, status, last_failure_at, failure_count, last_error, detail_json, updated_at)
            values (?, ?, 'DEGRADED', now(), 1, ?, ?::jsonb, now())
            on conflict (component) do update set
                display_name = excluded.display_name,
                status = 'DEGRADED',
                last_failure_at = now(),
                failure_count = nms_service_health.failure_count + 1,
                last_error = excluded.last_error,
                detail_json = excluded.detail_json,
                updated_at = now()
            """,
            component,
            displayName,
            error == null ? null : error.getMessage(),
            toJson(detail)
        );
    }

    public Map<String, Object> overview() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "select status, count(*) as count from nms_service_health group by status"
        );
        Map<String, Object> overview = new HashMap<>();
        long total = 0;
        for (Map<String, Object> row : rows) {
            String key = String.valueOf(row.get("status")).toLowerCase();
            Long count = ((Number) row.get("count")).longValue();
            overview.put(key, count);
            total += count;
        }
        overview.putIfAbsent("healthy", 0L);
        overview.putIfAbsent("degraded", 0L);
        overview.putIfAbsent("unknown", 0L);
        overview.put("total", total);
        return overview;
    }

    public List<Map<String, Object>> components() {
        return jdbcTemplate.queryForList(
            """
            select component, display_name, enabled, status, last_success_at, last_failure_at,
                   success_count, failure_count, last_error, detail_json, updated_at
            from nms_service_health
            order by component
            """
        );
    }

    public List<Map<String, Object>> schedulerRuns(int limit) {
        return jdbcTemplate.queryForList(
            """
            select id, job_name, status, started_at, finished_at, duration_ms, result_json, error_message
            from nms_scheduler_runs
            order by started_at desc
            limit ?
            """,
            Math.max(1, Math.min(limit, 200))
        );
    }

    private String toJson(Object detail) {
        try {
            return objectMapper.writeValueAsString(detail == null ? Map.of() : detail);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
