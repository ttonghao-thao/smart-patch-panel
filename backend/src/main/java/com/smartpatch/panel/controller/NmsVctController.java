package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsVctService;
import java.security.Principal;
import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/nms-vct")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsVctController {

    private final NmsVctService vctService;

    @GetMapping("/options")
    public Map<String, Object> options() {
        return vctService.options();
    }

    @GetMapping("/capabilities")
    public Map<String, Object> capabilities() {
        return vctService.capabilities();
    }

    @PostMapping("/manual")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> manualTest(
        @RequestParam(required = false) Long devicePortId,
        @RequestParam(required = false) Long switchPortId,
        @RequestParam(defaultValue = "false") boolean impactConfirmed,
        Principal principal
    ) {
        String operator = principal == null ? "system" : principal.getName();
        if (devicePortId != null) {
            return vctService.requestManualTestForDevicePort(devicePortId, "MANUAL", operator, impactConfirmed);
        }
        if (switchPortId == null) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "交换机端口不能为空");
        }
        return vctService.requestManualTest(switchPortId, "MANUAL", operator, impactConfirmed);
    }

    @PostMapping("/from-alert/{alertId}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> fromAlert(
        @PathVariable Long alertId,
        @RequestParam Long switchPortId,
        @RequestParam(defaultValue = "false") boolean impactConfirmed,
        Principal principal
    ) {
        return vctService.requestFromAlert(
            alertId,
            switchPortId,
            principal == null ? "system" : principal.getName(),
            impactConfirmed
        );
    }

    @GetMapping("/switches/{switchId}/readiness")
    public Map<String, Object> readiness(@PathVariable Long switchId) {
        return vctService.readiness(switchId);
    }

    @GetMapping("/switches/{switchId}/cli-config")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> cliConfig(@PathVariable Long switchId) {
        return vctService.cliConfig(switchId);
    }

    @PutMapping("/switches/{switchId}/cli-config")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> saveCliConfig(
        @PathVariable Long switchId,
        @RequestBody Map<String, Object> payload,
        Principal principal
    ) {
        return vctService.saveCliConfig(switchId, payload, principal == null ? "system" : principal.getName());
    }

    @PostMapping("/switches/{switchId}/probe-host-key")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> probeHostKey(
        @PathVariable Long switchId,
        @RequestBody Map<String, Object> payload
    ) {
        return vctService.probeHostKey(switchId, payload);
    }

    @PostMapping("/switches/{switchId}/test-connection")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> testConnection(@PathVariable Long switchId, Principal principal) {
        return vctService.testCliConfig(switchId, principal == null ? "system" : principal.getName());
    }

    @GetMapping("/history")
    public Map<String, Object> history(
        @RequestParam(required = false) Long switchId,
        @RequestParam(required = false) Long switchPortId,
        @RequestParam(required = false) String resultStatus,
        @RequestParam(required = false) Long devicePortId,
        @RequestParam(required = false) String jobStatus,
        @RequestParam(required = false) String triggerType,
        @RequestParam(required = false) LocalDate from,
        @RequestParam(required = false) LocalDate to,
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size
    ) {
        return vctService.history(switchId, switchPortId, devicePortId, resultStatus, jobStatus, triggerType, from, to, current, size);
    }

    @GetMapping("/jobs/{jobId}")
    public Map<String, Object> job(@PathVariable Long jobId) {
        return vctService.job(jobId);
    }
    @GetMapping("/jobs/{jobId}/output")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> output(@PathVariable Long jobId) {
        return vctService.output(jobId);
    }
}
