package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsCorrelationService;
import com.smartpatch.panel.service.NmsSnmpPollingService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/nms-operations")
@RequiredArgsConstructor
public class NmsOperationController {

    private final NmsSnmpPollingService snmpPollingService;
    private final NmsCorrelationService correlationService;

    @PostMapping("/snmp/switches/{id}/poll")
    public Map<String, Object> pollSwitch(@PathVariable Long id) {
        return snmpPollingService.pollSwitch(id);
    }

    @PostMapping("/snmp/poll-all")
    public Map<String, Object> pollAllSwitches() {
        return snmpPollingService.pollAllEnabled();
    }

    @PostMapping("/correlation/evaluate-all")
    public Map<String, Object> evaluateAllRelations() {
        return correlationService.evaluateAll();
    }
}
