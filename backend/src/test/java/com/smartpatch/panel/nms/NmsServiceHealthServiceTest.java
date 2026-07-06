package com.smartpatch.panel.nms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsServiceHealthServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NmsServiceHealthService service = new NmsServiceHealthService(jdbcTemplate, objectMapper);

    @Test
    void markSuccessUpsertsHealthyComponent() {
        service.markSuccess("SNMP_WORKER", "SNMP Worker", Map.of("success", 2, "failure", 1));

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(eq("""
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
            """), args.capture());
        assertThat(args.getValue()[0]).isEqualTo("SNMP_WORKER");
        assertThat(args.getValue()[1]).isEqualTo("SNMP Worker");
        assertThat(String.valueOf(args.getValue()[2])).contains("\"success\":2");
    }

    @Test
    void markFailureUpsertsDegradedComponentWithError() {
        service.markFailure("MQTT_CONSUMER", "MQTT Consumer", new IllegalStateException("broker down"), Map.of("topic", "线架系统/#"));

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(eq("""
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
            """), args.capture());
        assertThat(args.getValue()[0]).isEqualTo("MQTT_CONSUMER");
        assertThat(args.getValue()[2]).isEqualTo("broker down");
        assertThat(String.valueOf(args.getValue()[3])).contains("线架系统/#");
    }

    @Test
    void overviewCountsComponentsByStatus() {
        when(jdbcTemplate.queryForList(any(String.class))).thenReturn(List.of(
            Map.of("status", "HEALTHY", "count", 2L),
            Map.of("status", "DEGRADED", "count", 1L)
        ));

        Map<String, Object> overview = service.overview();

        assertThat(overview).containsEntry("healthy", 2L);
        assertThat(overview).containsEntry("degraded", 1L);
        assertThat(overview).containsEntry("total", 3L);
    }
}
