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
@lombok.extern.slf4j.Slf4j
public class VctJobRecovery {

    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        jdbcTemplate.queryForList("""
            update nms_vct_jobs
            set status = 'UNKNOWN', message = '服务重启，任务结果未确认，请核对后人工重测',
                finished_at = now(), updated_at = now()
            where status in ('PENDING', 'RUNNING')
            returning id, switch_id, switch_port_id
            """).forEach(job -> log.warn("VCT interrupted jobId={} switchId={} switchPortId={} status=UNKNOWN reason=service-restart",
                job.get("id"), job.get("switch_id"), job.get("switch_port_id")));
    }

    @Scheduled(
        initialDelayString = "${app.nms.vct.recovery-initial-delay-ms:30000}",
        fixedDelayString = "${app.nms.vct.recovery-fixed-delay-ms:60000}"
    )
    public void recoverAndDispatch() {
        List<Long> pendingJobs = jdbcTemplate.queryForList(
            "select id from nms_vct_jobs where status = 'PENDING' order by requested_at, id limit 100",
            Long.class
        );
        pendingJobs.forEach(jobId -> eventPublisher.publishEvent(new VctJobRequested(jobId)));
    }
}
