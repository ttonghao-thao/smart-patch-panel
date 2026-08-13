package com.smartpatch.panel.phase2;

import com.smartpatch.panel.nms.NmsAlertLifecycleService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AlertService {

    private final NmsAlertLifecycleService lifecycleService;

    public Map<String, Object> createAlert(String type, String severity, String sourceType, Long sourceId, String title, String content) {
        return lifecycleService.raise(type, severity, sourceType, sourceId, title, content, type + ":" + sourceType + ":" + sourceId, Map.of());
    }

    public Map<String, Object> createAlert(
        String type,
        String severity,
        String sourceType,
        Long sourceId,
        String title,
        String content,
        String mergeKey,
        Map<String, Object> evidence
    ) {
        return lifecycleService.raise(type, severity, sourceType, sourceId, title, content, mergeKey, evidence);
    }

    public Map<String, Object> transition(Long id, String status, String eventType, String operator, String message) {
        return lifecycleService.transition(id, eventType, operator, message);
    }
}
