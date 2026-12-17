package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class SnmpMacScanWorker {

    private final JdbcTemplate jdbcTemplate;
    private final SwitchSnmpBindingService bindingService;
    private final NmsSnmpPollingService pollingService;
    private final NmsMacMonitoringService macMonitoringService;

    @Async("snmpScanExecutor")
    public void execute(Long jobId) {
        if (jdbcTemplate.update("""
            update scan_jobs set status = 'RUNNING', started_at = now(), updated_at = now()
            where id = ? and status = 'PENDING'
            """, jobId) != 1) {
            return;
        }
        try {
            List<Map<String, Object>> targets = jdbcTemplate.queryForList("""
                select id, device_id, ip_address from scan_job_targets where job_id = ? order by id
                """, jobId);
            for (Map<String, Object> target : targets) {
                executeTarget(jobId, target);
                summarize(jobId);
            }
        } catch (RuntimeException error) {
            log.warn("SNMP scan interrupted jobId={} exception={}", jobId, FailureDetails.describe(error));
            markInterrupted(jobId, "INTERRUPTED", "扫描中断，剩余目标结果无法确认");
        }
        Long success = jdbcTemplate.queryForObject("select success_count::bigint from scan_jobs where id = ?", Long.class, jobId);
        if (success != null && success > 0) {
            try {
                macMonitoringService.analyzeRecentSnapshots("system");
            } catch (RuntimeException error) {
                log.warn("MAC analysis failed after SNMP scan jobId={} exception={}", jobId, FailureDetails.describe(error));
            }
        }
    }

    private void executeTarget(Long jobId, Map<String, Object> target) {
        Long targetId = (Long) target.get("id");
        if (jdbcTemplate.update("""
            update scan_job_targets set status = 'RUNNING', started_at = now()
            where id = ? and status = 'PENDING'
            """, targetId) != 1) {
            return;
        }
        Long deviceId = (Long) target.get("device_id");
        try {
            Long switchId = deviceId == null ? null : bindingService.syncDevice(deviceId);
            if (switchId == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "设备已删除、停用或 SNMP 配置不完整");
            }
            jdbcTemplate.update("update scan_job_targets set switch_id = ? where id = ? and status = 'RUNNING'", switchId, targetId);
            pollingService.pollScanTarget(switchId, jobId, targetId, (String) target.get("ip_address"));
        } catch (NmsSnmpPollingService.CollectionFailure error) {
            failTarget(targetId, "COLLECTION_FAILED", error.getReason());
        } catch (ResponseStatusException error) {
            failTarget(targetId, "TARGET_UNAVAILABLE", error.getReason());
        } catch (DataAccessException error) {
            log.warn("MAC scan database failure jobId={} targetId={} exception={}", jobId, targetId, FailureDetails.describe(error));
            failTarget(targetId, "COLLECTION_FAILED", "扫描目标或结果数据读取／保存失败，请检查后台服务日志");
        } catch (RuntimeException error) {
            log.warn("SNMP collection failed jobId={} targetId={} exception={}", jobId, targetId, FailureDetails.describe(error));
            failTarget(targetId, "COLLECTION_FAILED", "MAC 扫描后台处理异常，请管理员根据任务和目标编号检查日志");
        }
    }

    private void failTarget(Long targetId, String code, String message) {
        log.warn("MAC scan target failed targetId={} code={} reason={}", targetId, code, FailureDetails.field(message));
        jdbcTemplate.update("""
            update scan_job_targets set status = 'FAILED', finished_at = now(), error_code = ?, error_message = ?
            where id = ? and status = 'RUNNING'
            """, code, message, targetId);
    }

    public void markInterrupted(Long jobId, String code, String reason) {
        jdbcTemplate.update("""
            update scan_job_targets set status = 'UNKNOWN', finished_at = now(), error_code = ?, error_message = ?
            where job_id = ? and status in ('PENDING', 'RUNNING')
            """, code, reason, jobId);
        summarize(jobId);
    }

    private void summarize(Long jobId) {
        jdbcTemplate.update("""
            with counts as (
                select count(*) filter (where status = 'SUCCESS') as ok,
                       count(*) filter (where status = 'FAILED') as failed,
                       count(*) filter (where status = 'UNKNOWN') as unknown,
                       count(*) filter (where status in ('PENDING', 'RUNNING')) as active
                from scan_job_targets where job_id = ?
            )
            update scan_jobs job set success_count = c.ok, failure_count = c.failed, unknown_count = c.unknown,
                status = case when c.active > 0 then job.status when c.ok = job.total_count then 'SUCCESS'
                              when c.ok > 0 then 'PARTIAL_FAILED' when c.unknown > 0 then 'UNKNOWN' else 'FAILED' end,
                finished_at = case when c.active = 0 then coalesce(job.finished_at, now()) end, updated_at = now()
            from counts c where job.id = ?
            """, jobId, jobId);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedJobs() {
        jdbcTemplate.update("""
            update scan_jobs set status = 'UNKNOWN', finished_at = now(), updated_at = now(),
                error_message = '服务重启。旧任务没有逐台记录，无法确认剩余目标'
            where scan_type = 'SNMP_MAC' and target_mode is null and status in ('PENDING', 'RUNNING')
            """);
        List<Long> jobs = jdbcTemplate.queryForList("""
            select id from scan_jobs where scan_type = 'SNMP_MAC' and target_mode is not null
                and status in ('PENDING', 'RUNNING')
            """, Long.class);
        jobs.forEach(id -> markInterrupted(id, "SERVICE_RESTART", "服务重启，未确认采集结果；可人工重试"));
    }
}
