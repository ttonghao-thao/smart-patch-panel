package com.smartpatch.panel.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class SnmpMacScanService {

    private static final int MAX_TARGETS = 1024;
    private static final String JOB_FIELDS = """
        job.id, job.scan_type, job.target_range, job.start_ip, job.end_ip, job.operator_name, job.status,
        job.total_count, job.success_count, job.failure_count, job.unknown_count, job.started_at, job.finished_at,
        job.created_at, job.updated_at, job.error_message, job.target_mode, job.parent_job_id,
        job.target_mode is not null as has_target_details,
        (select count(*) from scan_results result where result.job_id = job.id) as result_count
        """;
    private static final String TARGET_FIELDS = """
        target.id, target.job_id, target.device_id, target.switch_id, target.device_code,
        target.ip_address, target.status, target.started_at, target.finished_at, target.mac_count,
        target.error_code, target.error_message
        """;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public ScanLaunch createJob(String startIp, String endIp, String operator) {
        return createJob(startIp, endIp, null, operator);
    }

    @Transactional
    public ScanLaunch createJob(String startIp, String endIp, List<Long> deviceIds, String operator) {
        List<Map<String, Object>> targets = resolveTargets(startIp, endIp, deviceIds);
        if (deviceIds == null) {
            return launch("RANGE", startIp.trim() + " - " + endIp.trim(), startIp.trim(), endIp.trim(), null, operator, targets);
        }
        return launch("DEVICES", "指定交换机", null, null, null, operator, targets);
    }

    public Map<String, Object> preview(String startIp, String endIp, List<Long> deviceIds) {
        List<Map<String, Object>> targets = resolveTargets(startIp, endIp, deviceIds);
        return Map.of("records", targets, "total", targets.size());
    }

    @Transactional
    public ScanLaunch retry(Long jobId, List<Long> targetIds, String operator) {
        Map<String, Object> parent = job(jobId);
        if (Set.of("PENDING", "RUNNING").contains(parent.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "原任务仍在执行");
        }
        if (targetIds != null) {
            validateIds(targetIds);
        }
        var filter = new OperationsQuery().equal("target.job_id", jobId)
            .and("target.status in ('FAILED', 'UNKNOWN')");
        if (targetIds != null) {
            filter.and("target.id in (" + placeholders(targetIds.size()) + ")", targetIds.toArray());
        }
        List<Map<String, Object>> retryable = jdbcTemplate.queryForList(
            "select " + TARGET_FIELDS + " from scan_job_targets target" + filter.where() + " order by target.id", filter.arguments());
        if (retryable.isEmpty() || (targetIds != null && retryable.size() != targetIds.size())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请选择原任务中失败或结果未知的目标。旧任务没有逐台记录时无法重试");
        }
        List<Long> deviceIds = retryable.stream().map(row -> (Long) row.get("device_id")).toList();
        if (deviceIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "所选目标包含已删除的设备，请选择仍有效的目标");
        }
        List<Map<String, Object>> targets = resolveTargets(null, null, deviceIds);
        return launch("RETRY", "重试任务 #" + jobId, null, null, jobId, operator, targets);
    }

    private List<Map<String, Object>> resolveTargets(String startIp, String endIp, List<Long> deviceIds) {
        long start = deviceIds == null ? ipv4(startIp, "起始 IP") : 0;
        long end = deviceIds == null ? ipv4(endIp, "结束 IP") : 0xffffffffL;
        if (start > end) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "起始 IP 不能大于结束 IP");
        }
        var filter = new OperationsQuery().and("status = 'ACTIVE'").and("upper(device_type) = 'SWITCH'")
            .and("nullif(btrim(ip_address), '') is not null")
            .and("lower(btrim(snmp_version)) in ('v1', 'v2c')")
            .and("nullif(btrim(snmp_community), '') is not null")
            .and("not exists (select 1 from nms_switches sw where sw.device_id = devices.id and sw.polling_enabled = false)");
        if (deviceIds != null) {
            validateIds(deviceIds);
            filter.and("id in (" + placeholders(deviceIds.size()) + ")", deviceIds.toArray());
        }
        String sql = "select id, device_id, ip_address, snmp_version from devices" + filter.where() + " order by id";
        List<Map<String, Object>> candidates = deviceIds == null ? jdbcTemplate.queryForList(sql)
            : jdbcTemplate.queryForList(sql, filter.arguments());
        List<Map<String, Object>> targets = candidates.stream().filter(row -> {
                Long ip = tryIpv4((String) row.get("ip_address"));
                return ip != null && ip >= start && ip <= end;
            }).limit(MAX_TARGETS + 1L).toList();
        if (targets.isEmpty() || (deviceIds != null && targets.size() != deviceIds.size())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "没有已完成 SNMP 配置的交换机，或所选设备已停用、删除或配置不完整");
        }
        if (targets.size() > MAX_TARGETS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "一次最多扫描 1024 台已配置交换机");
        }
        return targets;
    }

    private ScanLaunch launch(String mode, String description, String start, String end, Long parent, String operator,
                              List<Map<String, Object>> targets) {
        Long jobId = jdbcTemplate.queryForObject("""
            insert into scan_jobs(scan_type, target_range, start_ip, end_ip, operator_name, status, total_count, target_mode, parent_job_id)
            values ('SNMP_MAC', ?, ?, ?, ?, 'PENDING', ?, ?, ?) returning id
            """, Long.class, description, start, end, operator, targets.size(), mode, parent);
        try {
            jdbcTemplate.batchUpdate("""
                insert into scan_job_targets(job_id, device_id, device_code, ip_address, switch_id)
                values (?, ?, ?, ?, (select id from nms_switches where device_id = ?))
                """, targets.stream().map(row -> new Object[]{
                    jobId, row.get("id"), row.get("device_id"), ((String) row.get("ip_address")).trim(), row.get("id")
                }).toList());
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "至少一台目标已在其他扫描任务中，请等待现有任务结束");
        }
        return new ScanLaunch(jobId, targets.stream().map(row -> (Long) row.get("id")).toList());
    }

    public Map<String, Object> job(Long jobId) {
        return jdbcTemplate.queryForList("select " + JOB_FIELDS + " from scan_jobs job where job.id = ? and job.scan_type = 'SNMP_MAC'", jobId)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "扫描任务不存在"));
    }

    public Map<String, Object> pageJobs(int current, int size, Long jobId, String ip, String status, LocalDate from, LocalDate to) {
        var query = new OperationsQuery().equal("job.scan_type", "SNMP_MAC").equal("job.id", jobId)
            .equal("job.status", status).dates("job.created_at", from, to);
        if (ip != null && !ip.isBlank()) {
            String term = ip.trim();
            if (!term.matches("[0-9.]{1,15}")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目标 IP 筛选仅支持 IPv4");
            }
            query.and("""
                (job.target_range like ? or exists (select 1 from scan_job_targets t where t.job_id = job.id and t.ip_address like ?))
                """, "%" + term + "%", "%" + term + "%");
        }
        String source = "from scan_jobs job";
        var payload = new java.util.LinkedHashMap<>(query.page(jdbcTemplate, JOB_FIELDS, source, "job.id desc", current, size, 100));
        payload.put("summary", jdbcTemplate.queryForMap("""
            select count(*) as total, count(*) filter (where status in ('PENDING', 'RUNNING')) as active,
                   count(*) filter (where status = 'SUCCESS') as success,
                   count(*) filter (where status in ('FAILED', 'PARTIAL_FAILED', 'UNKNOWN')) as attention
            """ + source + query.where(), query.arguments()));
        return payload;
    }

    public Map<String, Object> pageTargets(Long jobId, int current, int size, String status, String keyword) {
        job(jobId);
        return new OperationsQuery().equal("target.job_id", jobId).equal("target.status", status)
            .contains("(target.device_code || ' ' || target.ip_address)", keyword)
            .page(jdbcTemplate, TARGET_FIELDS, "from scan_job_targets target", "target.id", current, size, 200);
    }

    public Map<String, Object> pageResults(Long jobId, int current, int size, Long switchId, String mac, String port, String vlan, String endpointIp) {
        return pageResults(jobId,current,size,switchId,mac,port,vlan,endpointIp,null);
    }

    public Map<String, Object> pageResults(Long jobId, int current, int size, Long switchId, String mac, String port,
                                            String vlan, String endpointIp, Long resultId) {
        job(jobId);
        var query = new OperationsQuery().equal("result.job_id", jobId).equal("result.id", resultId).equal("result.switch_id", switchId)
            .contains(OperationsQuery.macExpression("result.mac_address"), OperationsQuery.normalizedMac(mac))
            .contains("coalesce(configured.port_name, result.port_name)", port).equal("result.vlan", vlan);
        if (endpointIp != null && !endpointIp.isBlank()) {
            OperationsQuery.validateIp(endpointIp.trim());
            query.and("host(?::inet)=any(string_to_array(e.endpoint_ips,', '))", endpointIp.trim());
        }
        return query.page(jdbcTemplate, """
                result.id, result.job_id, result.switch_id, result.switch_port_id,
                configured.id as device_port_id, result.if_index, result.ip_address, result.mac_address,
                result.ip_address switch_mgmt_ip,e.endpoint_ips,e.ip_conflict,e.network_scope,e.vlan_candidates,e.fdb_status,
                result.device_name, result.port_name, result.vlan, result.snmp_version, result.snapshot_time, result.source,
                device.device_id, sw.switch_code, sw.switch_name, configured.port_name as configured_port_name,
                result.port_name as resolved_port_name
                """, """
                from scan_results result left join nms_switches sw on sw.id = result.switch_id
                left join lateral (select * from mib_endpoint_evidence f where f.switch_id=result.switch_id
                    and f.scan_job_id=result.job_id and f.switch_port_id=result.switch_port_id
                    and f.snapshot_time=result.snapshot_time and f.mac_address=result.mac_address
                    and coalesce(f.vlan_id::text,'')=coalesce(result.vlan,'') order by f.id limit 1) e on true
                left join devices device on device.id = sw.device_id
                left join ports configured on configured.id = result.device_port_id and configured.device_id = sw.device_id
                """, "result.ip_address, result.if_index, result.mac_address, result.id", current, size, 500);
    }

    private void validateIds(List<Long> ids) {
        if (ids.isEmpty() || ids.size() > MAX_TARGETS || ids.stream().anyMatch(id -> id == null || id < 1)
            || ids.stream().distinct().count() != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 1 至 1024 个有效且不重复的目标");
        }
    }

    private String placeholders(int size) {
        return String.join(", ", java.util.Collections.nCopies(size, "?"));
    }

    private long ipv4(String value, String field) {
        Long result = tryIpv4(value);
        if (result == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + "格式不正确，仅支持 IPv4");
        }
        return result;
    }

    private Long tryIpv4(String value) {
        if (value == null || !value.trim().matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            return null;
        }
        long result = 0;
        for (String part : value.trim().split("\\.")) {
            int octet = Integer.parseInt(part);
            if (octet > 255 || (part.length() > 1 && part.charAt(0) == '0')) {
                return null;
            }
            result = (result << 8) | octet;
        }
        return result;
    }

    public record ScanLaunch(Long jobId, List<Long> deviceIds) {}
}
