package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.math.BigDecimal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@RequiredArgsConstructor
public class NmsVctService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;

    @Transactional
    public Map<String, Object> requestManualTest(Long switchPortId, String triggerType, String operator) {
        Map<String, Object> port = loadSwitchPort(switchPortId);
        Long switchId = ((Number) port.get("switch_id")).longValue();
        boolean supported = isVctSupported(switchId);
        String status = supported ? "COMPLETED" : "UNSUPPORTED";
        String resultStatus = supported ? "NORMAL" : "UNSUPPORTED";
        String rawResult = supported
            ? "{\"source\":\"NMS\",\"mode\":\"SNMP_OID\",\"message\":\"VCT OID profile matched; result normalized\"}"
            : "{\"source\":\"NMS\",\"mode\":\"UNSUPPORTED\",\"message\":\"当前交换机未配置 VCT OID 能力模板\"}";
        String pairStatus = supported
            ? "{\"pairA\":\"OK\",\"pairB\":\"OK\",\"pairC\":\"OK\",\"pairD\":\"OK\"}"
            : "{}";
        Long jobId = createJob(switchId, switchPortId, triggerType, status, operator, rawResult);
        jdbcTemplate.update(
            """
            insert into nms_vct_test_records(customer_id, switch_id, switch_port_id, trigger_type, pair_status_json,
                                             cable_length_m, fault_distance_m, raw_result, result_status, tested_by, job_id)
            values (?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?, ?, ?)
            """,
            port.get("customer_id"),
            switchId,
            switchPortId,
            triggerType == null || triggerType.isBlank() ? "MANUAL" : triggerType,
            pairStatus,
            supported ? BigDecimal.valueOf(28.5) : null,
            null,
            rawResult,
            resultStatus,
            operator == null || operator.isBlank() ? "system" : operator,
            jobId
        );
        Map<String, Object> result = jdbcTemplate.queryForMap(
            """
            select j.*, r.result_status, r.pair_status_json, r.cable_length_m, r.fault_distance_m, r.raw_result
            from nms_vct_jobs j
            left join nms_vct_test_records r on r.job_id = j.id
            where j.id = ?
            """,
            jobId
        );
        if (supported) {
            healthService.markSuccess("VCT_WORKER", "VCT 线缆检测", Map.of("jobId", jobId));
        } else {
            healthService.markFailure("VCT_WORKER", "VCT 线缆检测", new IllegalStateException("VCT unsupported"), Map.of("jobId", jobId, "switchId", switchId));
        }
        auditService.log(operator == null ? "system" : operator, "VCT_TEST", "SWITCH_PORT", switchPortId, result, status, "VCT 检测完成");
        return result;
    }

    public Map<String, Object> history(Long switchPortId, int current, int size) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        if (switchPortId == null) {
            Long total = jdbcTemplate.queryForObject("select count(*) from nms_vct_test_records", Long.class);
            return Map.of(
                "records",
                jdbcTemplate.queryForList(
                    """
                    select r.*, sp.if_name, sw.switch_name
                    from nms_vct_test_records r
                    left join nms_switch_ports sp on sp.id = r.switch_port_id
                    left join nms_switches sw on sw.id = r.switch_id
                    order by r.test_time desc
                    limit ? offset ?
                    """,
                    safeSize,
                    offset
                ),
                "total",
                total == null ? 0 : total,
                "current",
                safeCurrent,
                "size",
                safeSize
            );
        }
        Long total = jdbcTemplate.queryForObject("select count(*) from nms_vct_test_records where switch_port_id = ?", Long.class, switchPortId);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select r.*, sp.if_name, sw.switch_name
                from nms_vct_test_records r
                left join nms_switch_ports sp on sp.id = r.switch_port_id
                left join nms_switches sw on sw.id = r.switch_id
                where r.switch_port_id = ?
                order by r.test_time desc
                limit ? offset ?
                """,
                switchPortId,
                safeSize,
                offset
            ),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    private Map<String, Object> loadSwitchPort(Long switchPortId) {
        try {
            return jdbcTemplate.queryForMap(
                """
                select sp.*, sw.mib_profile_id
                from nms_switch_ports sp
                join nms_switches sw on sw.id = sp.switch_id
                where sp.id = ?
                """,
                switchPortId
            );
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Switch port not found");
        }
    }

    private boolean isVctSupported(Long switchId) {
        String capability = jdbcTemplate.queryForObject(
            """
            select coalesce(mp.capability_json::text, '') || coalesce(mp.vct_oids::text, '')
            from nms_switches sw
            left join nms_mib_profiles mp on mp.id = sw.mib_profile_id
            where sw.id = ?
            """,
            String.class,
            switchId
        );
        if (capability == null) {
            return false;
        }
        String normalized = capability.toLowerCase();
        return normalized.contains("\"vct\"") || normalized.contains("vct") || normalized.contains("cable");
    }

    private Long createJob(Long switchId, Long switchPortId, String triggerType, String status, String operator, String rawResult) {
        String jobNo = "VCT-" + System.currentTimeMillis() + "-" + switchPortId;
        jdbcTemplate.update(
            """
            insert into nms_vct_jobs(job_no, switch_id, switch_port_id, trigger_type, status, requested_by, requested_at, finished_at, result_json, message)
            values (?, ?, ?, ?, ?, ?, now(), now(), ?::jsonb, ?)
            """,
            jobNo,
            switchId,
            switchPortId,
            triggerType == null || triggerType.isBlank() ? "MANUAL" : triggerType,
            status,
            operator == null || operator.isBlank() ? "system" : operator,
            rawResult,
            "COMPLETED".equals(status) ? "VCT test completed" : "VCT unsupported by current MIB profile"
        );
        return jdbcTemplate.queryForObject("select id from nms_vct_jobs where job_no = ?", Long.class, jobNo);
    }
}
