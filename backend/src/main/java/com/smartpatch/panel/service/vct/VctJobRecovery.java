package com.smartpatch.panel.service.vct;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VctJobRecovery {

    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        recoverAndDispatch();
    }

    @Scheduled(
        initialDelayString = "${app.nms.vct.recovery-initial-delay-ms:30000}",
        fixedDelayString = "${app.nms.vct.recovery-fixed-delay-ms:60000}"
    )
    public void recoverAndDispatch() {
        jdbcTemplate.update(
            """
            update nms_vct_jobs
            set status = 'PENDING', started_at = null,
                message = '检测到超时中断任务，等待重新执行', updated_at = now()
            where status = 'RUNNING'
              and started_at < now() - interval '5 minutes'
            """
        );
        List<Long> pendingJobs = jdbcTemplate.queryForList(
            "select id from nms_vct_jobs where status = 'PENDING' order by requested_at, id limit 100",
            Long.class
        );
        pendingJobs.forEach(jobId -> eventPublisher.publishEvent(new VctJobRequested(jobId)));
    }
}
