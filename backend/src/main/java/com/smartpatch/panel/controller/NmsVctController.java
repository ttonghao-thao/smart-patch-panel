package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsVctService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/nms-vct")
@RequiredArgsConstructor
public class NmsVctController {

    private final NmsVctService vctService;

    @PostMapping("/manual")
    public Map<String, Object> manualTest(@RequestParam Long switchPortId) {
        return vctService.requestManualTest(switchPortId, "MANUAL", "operator");
    }

    @PostMapping("/from-alert")
    public Map<String, Object> fromAlert(@RequestParam Long switchPortId) {
        return vctService.requestManualTest(switchPortId, "ALARM_TRIGGERED", "operator");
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
