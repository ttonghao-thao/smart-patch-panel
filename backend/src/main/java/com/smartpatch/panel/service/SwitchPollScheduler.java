package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import jakarta.annotation.PreDestroy;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
@Slf4j
public class SwitchPollScheduler {
    private final JdbcTemplate jdbc;
    private final NmsSnmpPollingService polling;
    private final NmsMacMonitoringService mac;
    private final Set<Long> pending = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32),r -> new Thread(r,"switch-poll"));
    @Value("${app.nms.snmp.enabled:false}") boolean enabled;
    @Value("${app.nms.snmp.fixed-delay-ms:300000}") long delay;
    @Value("${app.nms.snmp.extra-seconds:60}") int extra;
    @Value("${app.nms.metrics-days:30}") int metricsDays;
    @Value("${app.nms.trap-days:30}") int trapDays;
    @Value("${app.nms.mac-days:30}") int macDays;

    record Sample(long id) {}
    @TransactionalEventListener
    public void collected(Sample sample) { dirty.set(true); }

    @Scheduled(scheduler="switchScheduler",fixedDelay=10000)
    public void analyze() {
        if (dirty.getAndSet(false)) mac.analyzeRecentSnapshots();
    }

    private final Set<Long> checking = ConcurrentHashMap.newKeySet();

    @TransactionalEventListener
    public void received(SwitchTrapReceiver.Received event) {
        check(event.switchId());
    }

    private void check(long id) {
        if (!enabled || !checking.add(id)) return;
        try {
            workers.execute(() -> {
                try { polling.checkTrapPort(id); }
                catch (RuntimeException error) { log.warn("端口复查失败 switch={} type={}",id,FailureDetails.describe(error)); }
                finally { checking.remove(id); }
            });
        } catch (RejectedExecutionException full) {
            checking.remove(id);
            log.warn("Trap port check deferred switchId={} queued={} shutdown={}", id, workers.getQueue().size(), workers.isShutdown());
        }
    }

    @Scheduled(scheduler="switchScheduler",fixedDelay=5000)
    public void dispatch() {
        if (!enabled) return;
        jdbc.queryForList("""
            select distinct switch_id from switch_traps where port_check is null and switch_id is not null
            and if_index>0 and event_type in ('LINK_UP','LINK_DOWN') and received_at>=now()-interval '5 minutes'
            """,Long.class).forEach(this::check);
        for (Long id : jdbc.queryForList("""
            select sw.id from nms_switches sw left join devices d on d.id=sw.device_id
            where sw.polling_enabled and (d.id is null or d.status='ACTIVE')
              and nullif(trim(sw.mgmt_ip),'') is not null and lower(trim(sw.snmp_version)) in ('v1','v2c')
              and nullif(trim(sw.snmp_community),'') is not null and
              (last_poll_time is null or last_poll_time <= now()-coalesce(poll_seconds*1000,?)*interval '1 millisecond'
               or (recheck_at<=now() and last_poll_time<=now()-?*interval '1 second'))
            order by last_poll_time nulls first,sw.id limit 64
            """, Long.class,Math.max(delay,30000),Math.max(extra,10))) {
            if (!pending.add(id)) continue;
            try {
                workers.execute(() -> {
                    try {
                        polling.pollIfDue(id,Math.max(delay,30000),Math.max(extra,10));
                    } catch (RuntimeException failure) {
                        log.warn("采集未完成 switch={} type={}",id,FailureDetails.describe(failure));
                    } finally { pending.remove(id); }
                });
            } catch (RejectedExecutionException full) {
                pending.remove(id);
                log.warn("Switch poll deferred switchId={} queued={} shutdown={}", id, workers.getQueue().size(), workers.isShutdown());
                break;
            }
        }
    }

    @Scheduled(scheduler="switchScheduler",fixedDelay=600000,initialDelay=60000)
    public void retain() {
        prune("mib_neighbors","observed_at",macDays);
        prune("switch_metrics","sampled_at",metricsDays);
        prune("switch_port_samples","sampled_at",metricsDays);
        prune("switch_traps","last_seen_at",trapDays);
        prune("panel_state_changes","observed_at",metricsDays);
        if (macDays>0) jdbc.update("""
            delete from nms_mac_snapshots where id in (
                select s.id from nms_mac_snapshots s left join nms_switches sw on sw.id=s.switch_id
                where s.snapshot_time<now()-?*interval '1 day'
                  and s.snapshot_time is distinct from sw.last_successful_poll_at
                order by s.snapshot_time limit 10000)
            """,macDays);
    }

    private void prune(String table,String column,int days) {
        if (days<1) return;
        jdbc.update("delete from "+table+" where id in (select id from "+table+" where "+column+
            "<now()-?*interval '1 day' order by "+column+" limit 10000)",days);
    }

    @PreDestroy void stop() { workers.shutdownNow(); }
}
