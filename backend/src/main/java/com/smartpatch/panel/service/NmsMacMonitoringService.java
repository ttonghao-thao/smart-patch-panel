package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NmsMacMonitoringService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;

    @Transactional
    public Map<String, Object> analyzeRecentSnapshots() {
        return analyzeRecentSnapshots("system");
    }

    @Transactional
    public Map<String, Object> analyzeRecentSnapshots(String operator) {
        long started = System.currentTimeMillis();
        int overLimit = insertOverLimitEvents();
        int newMacs = insertNewMacEvents();
        int drift = insertDriftEvents();
        int changed = insertChangedEvents();
        int lost = insertLostEvents();
        int total = overLimit + newMacs + drift + changed + lost;
        Long snapshotCount = countRecentSnapshots();
        jdbcTemplate.update(
            """
            insert into nms_mac_analysis_runs(status, started_at, finished_at, snapshot_since, snapshots_scanned, events_created, alerts_created, error_message)
            values ('SUCCESS', to_timestamp(? / 1000.0), now(), now() - interval '30 minutes', ?, ?, 0, null)
            """,
            started,
            snapshotCount,
            total
        );
        Map<String, Object> result = Map.of(
            "overLimit", overLimit,
            "newMacs", newMacs,
            "drift", drift,
            "changed", changed,
            "lost", lost,
            "snapshots", snapshotCount,
            "events", total
        );
        healthService.markSuccess("MAC_ANALYZER", "MAC 监控", result);
        auditService.log(
            operator == null || operator.isBlank() ? "system" : operator,
            "MAC_ANALYZE",
            "NMS",
            null,
            result,
            "SUCCESS",
            "MAC 监控分析完成"
        );
        return result;
    }

    public Map<String, Object> dashboard() {
        Long activeMacs = jdbcTemplate.queryForObject(
            "select count(distinct mac_address) from nms_mac_snapshots where snapshot_time > now() - interval '30 minutes'",
            Long.class
        );
        Long openEvents = jdbcTemplate.queryForObject("select count(*) from nms_mac_events where status = 'OPEN'", Long.class);
        Long driftEvents = jdbcTemplate.queryForObject("select count(*) from nms_mac_events where event_type = 'MAC_DRIFT' and status = 'OPEN'", Long.class);
        Long overLimitEvents = jdbcTemplate.queryForObject("select count(*) from nms_mac_events where event_type = 'MAC_OVER_LIMIT' and status = 'OPEN'", Long.class);
        return Map.of(
            "activeMacs", value(activeMacs),
            "openEvents", value(openEvents),
            "driftEvents", value(driftEvents),
            "overLimitEvents", value(overLimitEvents),
            "recentEvents", jdbcTemplate.queryForList(
                """
                select e.*, sp.if_name, sw.switch_name
                from nms_mac_events e
                left join nms_switch_ports sp on sp.id = e.switch_port_id
                left join nms_switches sw on sw.id = sp.switch_id
                order by e.event_time desc
                limit 20
                """
            )
        );
    }

    public Map<String, Object> timeline(String macAddress, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        if (macAddress == null || macAddress.isBlank()) {
            return Map.of(
                "records",
                jdbcTemplate.queryForList(
                    """
                    select e.*, sp.if_name, sw.switch_name
                    from nms_mac_events e
                    left join nms_switch_ports sp on sp.id = e.switch_port_id
                    left join nms_switches sw on sw.id = sp.switch_id
                    order by e.event_time desc
                    limit ?
                    """,
                    safeLimit
                )
            );
        }
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select e.*, sp.if_name, sw.switch_name
                from nms_mac_events e
                left join nms_switch_ports sp on sp.id = e.switch_port_id
                left join nms_switches sw on sw.id = sp.switch_id
                where e.mac_address ilike ?
                order by e.event_time desc
                limit ?
                """,
                "%" + macAddress.trim() + "%",
                safeLimit
            )
        );
    }

    @Scheduled(fixedDelayString = "${app.nms.mac-monitor.fixed-delay-ms:180000}")
    public void scheduledAnalyze() {
        analyzeRecentSnapshots();
    }

    private int insertOverLimitEvents() {
        return jdbcTemplate.update(
            """
            insert into nms_mac_events(customer_id, relation_id, switch_port_id, event_type, mac_address, message, status)
            select max(s.customer_id), r.id, s.switch_port_id, 'MAC_OVER_LIMIT', min(s.mac_address),
                   '端口最近 30 分钟 MAC 数超过策略上限：' || count(distinct s.mac_address) || '/' || coalesce(r.mac_limit, 1),
                   'OPEN'
            from nms_mac_snapshots s
            left join nms_port_relations r on r.switch_port_id = s.switch_port_id
            where s.snapshot_time > now() - interval '30 minutes'
            group by r.id, s.switch_port_id, coalesce(r.mac_limit, 1)
            having count(distinct s.mac_address) > coalesce(r.mac_limit, 1)
               and not exists (
                   select 1 from nms_mac_events e
                   where e.switch_port_id = s.switch_port_id
                     and e.event_type = 'MAC_OVER_LIMIT'
                     and e.status = 'OPEN'
               )
            """
        );
    }

    private int insertNewMacEvents() {
        return jdbcTemplate.update(
            """
            insert into nms_mac_events(customer_id, relation_id, switch_port_id, event_type, mac_address, message, status)
            select distinct s.customer_id, r.id, s.switch_port_id, 'MAC_NEW', s.mac_address,
                   '发现未登记的新 MAC：' || s.mac_address,
                   'OPEN'
            from nms_mac_snapshots s
            left join nms_port_relations r on r.switch_port_id = s.switch_port_id
            where s.snapshot_time > now() - interval '30 minutes'
              and not exists (
                  select 1 from nms_terminal_macs t
                  where upper(t.mac_address) = upper(s.mac_address)
                    and (t.relation_id = r.id or t.switch_port_id = s.switch_port_id)
              )
              and not exists (
                  select 1 from nms_mac_events e
                  where upper(e.mac_address) = upper(s.mac_address)
                    and e.switch_port_id = s.switch_port_id
                    and e.event_type = 'MAC_NEW'
                    and e.status = 'OPEN'
              )
            """
        );
    }

    private int insertDriftEvents() {
        return jdbcTemplate.update(
            """
            insert into nms_mac_events(customer_id, switch_port_id, previous_switch_port_id, event_type, mac_address, message, status)
            select min(customer_id), max(switch_port_id), min(switch_port_id), 'MAC_DRIFT', mac_address,
                   '同一 MAC 在多个交换机端口出现',
                   'OPEN'
            from nms_mac_snapshots
            where snapshot_time > now() - interval '30 minutes'
            group by mac_address
            having count(distinct switch_port_id) > 1
               and not exists (
                   select 1 from nms_mac_events e
                   where upper(e.mac_address) = upper(nms_mac_snapshots.mac_address)
                     and e.event_type = 'MAC_DRIFT'
                     and e.status = 'OPEN'
               )
            """
        );
    }

    private int insertChangedEvents() {
        return jdbcTemplate.update(
            """
            insert into nms_mac_events(customer_id, relation_id, switch_port_id, event_type, mac_address, previous_switch_port_id, message, status)
            select distinct s.customer_id, t.relation_id, s.switch_port_id, 'MAC_CHANGE', s.mac_address, t.switch_port_id,
                   '登记 MAC 出现在非基线端口',
                   'OPEN'
            from nms_mac_snapshots s
            join nms_terminal_macs t on upper(t.mac_address) = upper(s.mac_address)
            where s.snapshot_time > now() - interval '30 minutes'
              and t.switch_port_id is not null
              and t.switch_port_id <> s.switch_port_id
              and not exists (
                  select 1 from nms_mac_events e
                  where upper(e.mac_address) = upper(s.mac_address)
                    and e.switch_port_id = s.switch_port_id
                    and e.event_type = 'MAC_CHANGE'
                    and e.status = 'OPEN'
              )
            """
        );
    }

    private int insertLostEvents() {
        return jdbcTemplate.update(
            """
            insert into nms_mac_events(customer_id, relation_id, switch_port_id, event_type, mac_address, message, status)
            select t.customer_id, t.relation_id, t.switch_port_id, 'MAC_LOST', t.mac_address,
                   '基线 MAC 最近 30 分钟未在交换机 MAC 表中出现',
                   'OPEN'
            from nms_terminal_macs t
            where t.baseline = true
              and not exists (
                  select 1 from nms_mac_snapshots s
                  where upper(s.mac_address) = upper(t.mac_address)
                    and s.snapshot_time > now() - interval '30 minutes'
              )
              and not exists (
                  select 1 from nms_mac_events e
                  where upper(e.mac_address) = upper(t.mac_address)
                    and e.event_type = 'MAC_LOST'
                    and e.status = 'OPEN'
              )
            """
        );
    }

    private Long countRecentSnapshots() {
        Long count = jdbcTemplate.queryForObject(
            "select count(*) from nms_mac_snapshots where snapshot_time > now() - interval '30 minutes'",
            Long.class
        );
        return value(count);
    }

    private long value(Long count) {
        return count == null ? 0 : count;
    }
}
