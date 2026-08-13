package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.SnmpMacScanService;
import com.smartpatch.panel.service.SnmpMacScanWorker;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/scan-jobs")
@RequiredArgsConstructor
public class ScanController {

    private final SnmpMacScanService scanService;
    private final SnmpMacScanWorker scanWorker;

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> create(@RequestBody ScanRequest request, Principal principal) {
        SnmpMacScanService.ScanLaunch launch = scanService.createJob(
            request.startIp(),
            request.endIp(),
            principal == null ? "system" : principal.getName()
        );
        try {
            scanWorker.execute(launch.jobId(), launch.deviceIds());
        } catch (RuntimeException error) {
            scanService.failJob(launch.jobId(), "扫描任务调度失败");
            throw error;
        }
        return scanService.job(launch.jobId());
    }

    @GetMapping
    public Map<String, Object> jobs(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size
    ) {
        return scanService.pageJobs(current, size);
    }

    @GetMapping("/{id}")
    public Map<String, Object> job(@PathVariable Long id) {
        return scanService.job(id);
    }

    @GetMapping("/{id}/results")
    public Map<String, Object> results(
        @PathVariable Long id,
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "100") int size
    ) {
        return scanService.pageResults(id, current, size);
    }

    public record ScanRequest(String startIp, String endIp) {
    }
}
