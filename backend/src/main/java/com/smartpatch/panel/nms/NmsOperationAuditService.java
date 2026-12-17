package com.smartpatch.panel.nms;

import com.smartpatch.panel.common.FailureDetails;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class NmsOperationAuditService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void log(String operator, String action, String targetType, Object targetId, Object payload, String status, String message) {
        if (status != null && (status.contains("FAIL") || "UNKNOWN".equals(status) || "TIMEOUT".equals(status))) {
            log.warn("SPP operation failed action={} targetType={} targetId={} status={}",
                action, targetType, FailureDetails.field(targetId), status);
        }
        jdbcTemplate.update(
            """
            insert into nms_operation_logs(operator_name, action, target_type, target_id, request_payload, result_status, message)
            values (?, ?, ?, ?, ?::jsonb, ?, ?)
            """,
            operator,
            action,
            targetType,
            targetId == null ? null : String.valueOf(targetId),
            toJson(payload),
            status == null ? "SUCCESS" : status,
            message
        );
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            log.error("Audit serialization failed exception={}", FailureDetails.describe(e));
            return "{}";
        }
    }
}
