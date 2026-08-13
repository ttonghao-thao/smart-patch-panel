package com.smartpatch.panel.service;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class SnmpMacScanWorker {

    private final JdbcTemplate jdbcTemplate;
    private final SwitchSnmpBindingService bindingService;
    private final NmsSnmpPollingService pollingService;
    private final NmsMacMonitoringService macMonitoringService;

    @Async("snmpScanExecutor")
    public void execute(Long jobId, List<Long> deviceIds) {
        jdbcTemplate.update("update scan_jobs set status = 'RUNNING', started_at = now(), updated_at = now() where id = ?", jobId);
        int success = 0;
        int failure = 0;
        String lastError = null;
        for (Long deviceId : deviceIds) {
            Long switchId = null;
            try {
                switchId = bindingService.syncDevice(deviceId);
                if (switchId == null) {
                    throw new IllegalStateException("Switch SNMP configuration changed before scan execution");
                }
                pollingService.pollSwitchForMacScan(switchId, jobId);
                success++;
            } catch (RuntimeException error) {
                failure++;
                lastError = safeMessage(error);
                log.warn("SNMP MAC scan failed jobId={} deviceId={}", jobId, deviceId, error);
                if (switchId != null) {
                    jdbcTemplate.update(
                        "update nms_switches set online_status = 'OFFLINE', last_poll_time = now(), updated_at = now() where id = ?",
                        switchId
                    );
                }
            }
            jdbcTemplate.update(
                "update scan_jobs set success_count = ?, failure_count = ?, error_message = ?, updated_at = now() where id = ?",
                success,
                failure,
                lastError,
                jobId
            );
        }
        String status = failure == 0 ? "SUCCESS" : success == 0 ? "FAILED" : "PARTIAL_FAILED";
        jdbcTemplate.update(
            "update scan_jobs set status = ?, success_count = ?, failure_count = ?, error_message = ?, finished_at = now(), updated_at = now() where id = ?",
            status,
            success,
            failure,
            lastError,
            jobId
        );
        if (success > 0) {
            try {
                macMonitoringService.analyzeRecentSnapshots("system");
            } catch (RuntimeException error) {
                log.warn("MAC analysis failed after SNMP scan jobId={}", jobId, error);
            }
        }
    }

    private String safeMessage(RuntimeException error) {
        String value = error.getMessage();
        if (value == null || value.isBlank()) {
            return "SNMP 采集失败";
        }
        String normalized = value.replaceAll("[\\r\\n]+", " ").trim();
        return normalized.length() <= 1000 ? normalized : normalized.substring(0, 1000);
    }
}
