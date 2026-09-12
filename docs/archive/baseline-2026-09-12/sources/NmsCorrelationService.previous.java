package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NmsCorrelationService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;

    @Transactional
    public void evaluateRelation(Long relationId) {
        Map<String, Object> status = jdbcTemplate.queryForMap(
            "select id, computed_status from nms_relation_status_view where id = ?",
            relationId
        );
        jdbcTemplate.update(
            """
            update nms_port_relations
            set relation_status = ?,
                last_evaluated_at = now(),
                updated_at = now()
            where id = ?
            """,
            String.valueOf(status.get("computed_status")),
            relationId
        );
    }

    @Transactional
    public Map<String, Object> evaluateAll() {
        long started = System.currentTimeMillis();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "select id, computed_status from nms_relation_status_view"
        );
        int updated = 0;
        for (Map<String, Object> row : rows) {
            jdbcTemplate.update(
                """
                update nms_port_relations
                set relation_status = ?,
                    last_evaluated_at = now(),
                    updated_at = now()
                where id = ?
                """,
                String.valueOf(row.get("computed_status")),
                ((Number) row.get("id")).longValue()
            );
            updated++;
        }
        Map<String, Object> result = Map.of("updated", updated);
        healthService.markSuccess("CORRELATION_ENGINE", "关联分析引擎", result);
        recordSchedulerRun("CORRELATION_EVALUATE_ALL", "SUCCESS", started, "{\"updated\":" + updated + "}", null);
        auditService.log("system", "CORRELATION_EVALUATE_ALL", "NMS", null, result, "SUCCESS", "关联分析完成");
        return result;
    }

    @Scheduled(fixedDelayString = "${app.nms.correlation.fixed-delay-ms:60000}")
    public void scheduledEvaluateAll() {
        try {
            evaluateAll();
        } catch (RuntimeException ex) {
            healthService.markFailure("CORRELATION_ENGINE", "关联分析引擎", ex, Map.of());
            recordSchedulerRun("CORRELATION_EVALUATE_ALL", "FAILED", System.currentTimeMillis(), "{}", ex.getMessage());
            throw ex;
        }
    }

    private void recordSchedulerRun(String jobName, String status, long started, String resultJson, String errorMessage) {
        jdbcTemplate.update(
            """
            insert into nms_scheduler_runs(job_name, status, started_at, finished_at, duration_ms, result_json, error_message)
            values (?, ?, to_timestamp(? / 1000.0), now(), ?, ?::jsonb, ?)
            """,
            jobName,
            status,
            started,
            System.currentTimeMillis() - started,
            resultJson,
            errorMessage
        );
    }
}
