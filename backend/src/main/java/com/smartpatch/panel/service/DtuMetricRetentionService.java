package com.smartpatch.panel.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DtuMetricRetentionService {

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(cron = "${app.ops-monitor.retention-cron:0 17 * * * *}")
    public void purgeExpiredMetrics() {
        purgeExpiredStatusMetrics();
        purgeExpiredEnvironmentReadings();
    }

    public int purgeExpiredStatusMetrics() {
        return jdbcTemplate.update(
            "delete from dtu_status_metric_readings where coalesce(sample_time, created_at) < now() - interval '7 days'"
        );
    }

    public int purgeExpiredEnvironmentReadings() {
        return jdbcTemplate.update(
            "delete from dtu_env_readings where coalesce(sensor_update_time, created_at) < now() - interval '7 days'"
        );
    }
}
