package com.smartpatch.panel.service;

import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DtuMetricRetentionServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final DtuMetricRetentionService service = new DtuMetricRetentionService(jdbcTemplate);

    @Test
    void purgesStatusAndEnvironmentReadingsOlderThanSevenDays() {
        service.purgeExpiredMetrics();

        verify(jdbcTemplate).update("delete from dtu_status_metric_readings where coalesce(sample_time, created_at) < now() - interval '7 days'");
        verify(jdbcTemplate).update("delete from dtu_env_readings where coalesce(sensor_update_time, created_at) < now() - interval '7 days'");
    }
}
