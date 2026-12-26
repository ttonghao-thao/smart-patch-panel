package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.SnmpMacScanService;
import com.smartpatch.panel.service.SnmpMacScanWorker;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/scan-jobs")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ScanController {

    private final SnmpMacScanService scanService;
    private final SnmpMacScanWorker scanWorker;

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> create(@RequestBody ScanRequest request, Principal principal) {
        return dispatch(scanService.createJob(request.startIp(), request.endIp(), request.deviceIds(), principal.getName()));
    }

    @PostMapping("/preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> preview(@RequestBody ScanRequest request) {
        return scanService.preview(request.startIp(), request.endIp(), request.deviceIds());
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> retry(@PathVariable Long id, @RequestBody(required = false) RetryRequest request, Principal principal) {
        return dispatch(scanService.retry(id, request == null ? null : request.targetIds(), principal.getName()));
    }

    private Map<String, Object> dispatch(SnmpMacScanService.ScanLaunch launch) {
        try {
            scanWorker.execute(launch.jobId());
        } catch (RuntimeException error) {
            scanWorker.markInterrupted(launch.jobId(), "DISPATCH_FAILED", "扫描队列繁忙，任务未执行");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "扫描队列繁忙，请在任务历史重试");
        }
        return scanService.job(launch.jobId());
    }

    @GetMapping
    public Map<String, Object> jobs(
        @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) Long jobId, @RequestParam(required = false) String ip,
        @RequestParam(required = false) String status, @RequestParam(required = false) LocalDate from,
        @RequestParam(required = false) LocalDate to
    ) {
        return scanService.pageJobs(current, size, jobId, ip, status, from, to);
    }

    @GetMapping("/{id}")
    public Map<String, Object> job(@PathVariable Long id) {
        return scanService.job(id);
    }

    @GetMapping("/{id}/targets")
    public Map<String, Object> targets(
        @PathVariable Long id, @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String status, @RequestParam(required = false) String keyword
    ) {
        return scanService.pageTargets(id, current, size, status, keyword);
    }

    @GetMapping("/{id}/results")
    public Map<String, Object> results(
        @PathVariable Long id, @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "100") int size,
        @RequestParam(required = false) Long switchId, @RequestParam(required = false) String mac,
        @RequestParam(required = false) String port, @RequestParam(required = false) String vlan,
        @RequestParam(required = false) String endpointIp, @RequestParam(required = false) Long resultId
    ) {
        return scanService.pageResults(id, current, size, switchId, mac, port, vlan, endpointIp, resultId);
    }

    public record ScanRequest(String startIp, String endIp, List<Long> deviceIds) {}
    public record RetryRequest(List<Long> targetIds) {}
}
