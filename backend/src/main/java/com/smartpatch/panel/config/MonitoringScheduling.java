package com.smartpatch.panel.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class MonitoringScheduling {
    // Keep the existing default single-thread scheduling semantics for MQTT and the other jobs.
    @Bean
    ThreadPoolTaskScheduler taskScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("scheduling-");
        return scheduler;
    }

    @Bean
    ThreadPoolTaskScheduler accessScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("access-poll-");
        scheduler.setPoolSize(2);
        return scheduler;
    }

    @Bean
    ThreadPoolTaskScheduler switchScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("switch-analysis-");
        scheduler.setPoolSize(2);
        return scheduler;
    }
}
