package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class SnmpMacScanService {

    private static final int MAX_CONFIGURED_TARGETS = 1024;

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public ScanLaunch createJob(String startIp, String endIp, String operatorName) {
        long start = ipv4(startIp, "起始 IP");
        long end = ipv4(endIp, "结束 IP");
        if (start > end) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "起始 IP 不能大于结束 IP");
        }

        List<Map<String, Object>> devices = jdbcTemplate.queryForList(
            """
                select id, device_id, ip_address, snmp_version
                from devices
                where status = 'ACTIVE'
                  and upper(device_type) = 'SWITCH'
                  and nullif(btrim(ip_address), '') is not null
                  and lower(btrim(snmp_version)) in ('v1', 'v2c')
                  and nullif(btrim(snmp_community), '') is not null
                order by id
                """
        );
        List<Long> targets = new ArrayList<>();
        for (Map<String, Object> device : devices) {
            Long value = tryIpv4(String.valueOf(device.get("ip_address")));
            if (value != null && value >= start && value <= end) {
                targets.add(((Number) device.get("id")).longValue());
            }
        }
        if (targets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该 IP 范围内没有已完成 SNMP 配置的交换机");
        }
        if (targets.size() > MAX_CONFIGURED_TARGETS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "一次最多扫描 1024 台已配置交换机");
        }
        Long jobId = jdbcTemplate.queryForObject(
            """
                insert into scan_jobs(
                    scan_type, target_range, start_ip, end_ip, operator_name,
                    status, total_count, success_count, failure_count
                ) values ('SNMP_MAC', ?, ?, ?, ?, 'PENDING', ?, 0, 0)
                returning id
                """,
            Long.class,
            startIp.trim() + " - " + endIp.trim(),
            startIp.trim(),
            endIp.trim(),
            operatorName,
            targets.size()
        );
        return new ScanLaunch(jobId, List.copyOf(targets));
    }

    public Map<String, Object> job(Long jobId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select job.*,
                       (select count(*) from scan_results result where result.job_id = job.id) as result_count
                from scan_jobs job
                where job.id = ?
                """,
            jobId
        );
        if (rows.size() != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "扫描任务不存在");
        }
        return rows.get(0);
    }

    public void failJob(Long jobId, String message) {
        jdbcTemplate.update(
            "update scan_jobs set status = 'FAILED', error_message = ?, finished_at = now(), updated_at = now() where id = ?",
            safeMessage(message),
            jobId
        );
    }

    public Map<String, Object> pageJobs(int current, int size) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        int offset = (safeCurrent - 1) * safeSize;
        Long total = jdbcTemplate.queryForObject("select count(*) from scan_jobs where scan_type = 'SNMP_MAC'", Long.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", jdbcTemplate.queryForList(
            """
                select job.*,
                       (select count(*) from scan_results scan_result where scan_result.job_id = job.id) as result_count
                from scan_jobs job
                where job.scan_type = 'SNMP_MAC'
                order by job.id desc
                limit ? offset ?
                """,
            safeSize,
            offset
        ));
        result.put("total", total == null ? 0 : total);
        result.put("current", safeCurrent);
        result.put("size", safeSize);
        return result;
    }

    public Map<String, Object> pageResults(Long jobId, int current, int size) {
        job(jobId);
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 500);
        int offset = (safeCurrent - 1) * safeSize;
        Long total = jdbcTemplate.queryForObject("select count(*) from scan_results where job_id = ?", Long.class, jobId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", jdbcTemplate.queryForList(
            """
                select result.*, device.device_id, scan_switch.switch_code, scan_switch.switch_name,
                       coalesce(port.if_name, result.port_name) as resolved_port_name
                from scan_results result
                join nms_switches scan_switch on scan_switch.id = result.switch_id
                left join devices device on device.id = scan_switch.device_id
                left join nms_switch_ports port on port.id = result.switch_port_id
                where result.job_id = ?
                order by result.ip_address, result.if_index, result.mac_address, result.id
                limit ? offset ?
                """,
            jobId,
            safeSize,
            offset
        ));
        result.put("total", total == null ? 0 : total);
        result.put("current", safeCurrent);
        result.put("size", safeSize);
        return result;
    }

    private long ipv4(String value, String field) {
        Long result = tryIpv4(value);
        if (result == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + "格式不正确，仅支持 IPv4");
        }
        return result;
    }

    private Long tryIpv4(String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.trim().split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        long result = 0;
        for (String part : parts) {
            if (part.isEmpty() || !part.chars().allMatch(Character::isDigit)) {
                return null;
            }
            try {
                int octet = Integer.parseInt(part);
                if (octet < 0 || octet > 255) {
                    return null;
                }
                result = (result << 8) | octet;
            } catch (NumberFormatException error) {
                return null;
            }
        }
        return result;
    }

    private String safeMessage(String value) {
        if (value == null || value.isBlank()) {
            return "扫描任务执行失败";
        }
        String normalized = value.replaceAll("[\\r\\n]+", " ").trim();
        return normalized.length() <= 1000 ? normalized : normalized.substring(0, 1000);
    }

    public record ScanLaunch(Long jobId, List<Long> deviceIds) {
    }
}
