package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsVctService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/nms-vct")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsVctController {

    private final NmsVctService vctService;

    @PostMapping("/manual")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> manualTest(@RequestParam Long switchPortId, Principal principal) {
        return vctService.requestManualTest(switchPortId, "MANUAL", principal == null ? "system" : principal.getName());
    }

    @PostMapping("/from-alert")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> fromAlert(@RequestParam Long switchPortId, Principal principal) {
        return vctService.requestManualTest(switchPortId, "ALARM_TRIGGERED", principal == null ? "system" : principal.getName());
    }

    @GetMapping("/history")
    public Map<String, Object> history(
        @RequestParam(required = false) Long switchPortId,
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size
    ) {
        return vctService.history(switchPortId, current, size);
    }
}
