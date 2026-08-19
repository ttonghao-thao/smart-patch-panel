package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@RequiredArgsConstructor
public class NmsMacMonitoringService {

    private final JdbcTemplate jdbcTemplate;
    private final NmsServiceHealthService healthService;
    private final NmsOperationAuditService auditService;

    /**
     * MAC monitoring is intentionally based on the current rack planning model.
     * The old nms_port_relations/nms_terminal_macs tables are retained for
     * compatibility, but new events must be traceable to planned_port_links and
     * the information-point MAC profile.
     */
    @Transactional
    public Map<String, Object> analyzeRecentSnapshots() {
        return analyzeRecentSnapshots("system");
    }

    @Transactional
    public Map<String, Object> analyzeRecentSnapshots(String operator) {
        long started = System.currentTimeMillis();
        int overLimit = insertOverLimitEvents();
        int newMacs = insertNewMacEvents();
        int changed = insertChangedEvents();
        int moved = insertMovedEvents();
        int drift = insertDriftEvents();
        int flapping = insertFlappingEvents();
        int lost = insertLostEvents();
        int recovered = recoverResolvedEvents();
        int total = overLimit + newMacs + changed + moved + drift + flapping + lost;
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
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("overLimit", overLimit);
        result.put("newMacs", newMacs);
        result.put("changed", changed);
        result.put("moved", moved);
        result.put("drift", drift);
        result.put("flapping", flapping);
        result.put("lost", lost);
        result.put("recovered", recovered);
        result.put("snapshots", snapshotCount == null ? 0L : snapshotCount);
        result.put("events", total);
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
            "select count(distinct regexp_replace(upper(trim(mac_address)), '[:.-]', '', 'g')) from nms_mac_snapshots where snapshot_time > now() - interval '30 minutes'",
            Long.class
        );
        Long openEvents = jdbcTemplate.queryForObject(
            "select count(*) from nms_mac_events where status not in ('CLOSED', 'RECOVERED')",
            Long.class
        );
        Long driftEvents = jdbcTemplate.queryForObject(
            "select count(*) from nms_mac_events where event_type in ('MAC_DRIFT', 'MAC_MOVED', 'MAC_FLAPPING') and status not in ('CLOSED', 'RECOVERED')",
            Long.class
        );
        Long overLimitEvents = jdbcTemplate.queryForObject(
            "select count(*) from nms_mac_events where event_type = 'MAC_OVER_LIMIT' and status not in ('CLOSED', 'RECOVERED')",
            Long.class
        );
        Long monitoredSwitches = jdbcTemplate.queryForObject(
            """
            select count(*) from nms_switches
            where polling_enabled = true
              and nullif(trim(mgmt_ip), '') is not null
              and lower(coalesce(snmp_version, '')) in ('v1', 'v2c')
              and nullif(trim(snmp_community), '') is not null
            """,
            Long.class
        );
        Long onlineSwitches = jdbcTemplate.queryForObject(
            """
            select count(*) from nms_switches
            where polling_enabled = true and online_status = 'ONLINE'
              and nullif(trim(mgmt_ip), '') is not null
              and lower(coalesce(snmp_version, '')) in ('v1', 'v2c')
              and nullif(trim(snmp_community), '') is not null
              and last_poll_time > now() - interval '30 minutes'
            """,
            Long.class
        );
        Long baselinePorts = jdbcTemplate.queryForObject(
            """
            select count(distinct link.port_a_id)
            from planned_port_links link
            join ports switch_port on switch_port.id = link.port_a_id
            join devices switch_device on switch_device.id = switch_port.device_id
            join info_point_profiles profile on profile.info_point_id = link.info_point_id
            where link.status = 'ACTIVE'
              and switch_device.device_type = 'SWITCH'
              and switch_device.status = 'ACTIVE'
              and nullif(trim(profile.mac_address), '') is not null
            """,
            Long.class
        );
        Object latestSnapshotAt = jdbcTemplate.queryForObject(
            "select max(snapshot_time) from nms_mac_snapshots",
            Object.class
        );
        Object latestAnalysisAt = jdbcTemplate.queryForObject(
            "select max(finished_at) from nms_mac_analysis_runs where status = 'SUCCESS'",
            Object.class
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("activeMacs", value(activeMacs));
        result.put("openEvents", value(openEvents));
        result.put("driftEvents", value(driftEvents));
        result.put("overLimitEvents", value(overLimitEvents));
        result.put("monitoredSwitches", value(monitoredSwitches));
        result.put("onlineSwitches", value(onlineSwitches));
        result.put("baselinePorts", value(baselinePorts));
        result.put("latestSnapshotAt", latestSnapshotAt);
        result.put("latestAnalysisAt", latestAnalysisAt);
        result.put("recentEvents", recentEvents());
        return result;
    }

    public Map<String, Object> timeline(String macAddress, String eventType, String status, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        List<Object> args = new ArrayList<>();
        List<String> predicates = new ArrayList<>();
        if (macAddress != null && !macAddress.isBlank()) {
            predicates.add("e.mac_address ilike ?");
            args.add("%" + macAddress.trim() + "%");
        }
        if (eventType != null && !eventType.isBlank()) {
            predicates.add("e.event_type = ?");
            args.add(eventType.trim().toUpperCase());
        }
        if (status != null && !status.isBlank()) {
            predicates.add("e.status = ?");
            args.add(status.trim().toUpperCase());
        }
        String where = predicates.isEmpty() ? "" : "where " + String.join(" and ", predicates);
        args.add(safeLimit);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select e.*, sp.if_name, sw.switch_name,
                       ip.code as info_point_code,
                       profile.mac_address as expected_mac
                from nms_mac_events e
                left join nms_switch_ports sp on sp.id = e.switch_port_id
                left join nms_switches sw on sw.id = sp.switch_id
                left join planned_port_links link on link.id = nullif(e.detail_json->>'planned_link_id', '')::bigint
                left join info_points ip on ip.id = link.info_point_id
                left join info_point_profiles profile on profile.info_point_id = ip.id
                """ + where + " order by e.event_time desc limit ?",
                args.toArray()
            )
        );
    }

    public Map<String, Object> timeline(String macAddress, int limit) {
        return timeline(macAddress, null, null, limit);
    }

    @Transactional
    public Map<String, Object> upsertPolicy(Map<String, Object> request, String operator) {
        request = request == null ? Map.of() : request;
        Long devicePortId = number(request.get("devicePortId"));
        Long legacySwitchPortId = number(request.get("switchPortId"));
        if (devicePortId == null && legacySwitchPortId != null) {
            List<Long> migratedIds = jdbcTemplate.queryForList(
                "select device_port_id from nms_switch_ports where id = ? and device_port_id is not null",
                Long.class,
                legacySwitchPortId
            );
            devicePortId = migratedIds.isEmpty() ? null : migratedIds.get(0);
        }
        if (devicePortId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "交换机端口不能为空");
        }
        Integer macLimit = integer(request.get("macLimit"), 1);
        if (macLimit < 1 || macLimit > 4096) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC 上限必须在 1 到 4096 之间");
        }
        String portRole = text(request.get("portRole"), "NORMAL_TERMINAL").toUpperCase();
        if (!List.of("NORMAL_TERMINAL", "AP_BRIDGE", "UPLINK").contains(portRole)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的端口角色");
        }
        String macPolicy = text(request.get("macPolicy"), "STRICT_SINGLE").toUpperCase();
        if (!List.of("STRICT_SINGLE", "AP_BRIDGE").contains(macPolicy)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的 MAC 策略");
        }
        Integer lostGraceSeconds = integer(request.get("lostGraceSeconds"), 180);
        Integer flappingWindowSeconds = integer(request.get("flappingWindowSeconds"), 300);
        Integer flappingThreshold = integer(request.get("flappingThreshold"), 5);
        if (lostGraceSeconds < 30 || flappingWindowSeconds < 60 || flappingThreshold < 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC 监控时间窗口或震荡阈值不合法");
        }
        List<Map<String, Object>> portRows = jdbcTemplate.queryForList(
            """
            select port.id as device_port_id, observed.id as switch_port_id
            from ports port
            join devices device on device.id = port.device_id
            left join nms_switches sw on sw.device_id = device.id
            left join nms_switch_ports observed
              on observed.switch_id = sw.id and observed.device_port_id = port.id and observed.status <> 'STALE'
            where port.id = ? and device.status = 'ACTIVE' and device.device_type = 'SWITCH'
            """,
            devicePortId
        );
        if (portRows.size() != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交换机端口不存在");
        }
        Long switchPortId = number(portRows.get(0).get("switch_port_id"));
        String policyName = text(request.get("policyName"), "端口 MAC 监控策略");
        int updated = jdbcTemplate.update(
            """
            update nms_mac_policies
            set policy_name = ?, port_role = ?, mac_policy = ?, mac_limit = ?,
                lost_grace_seconds = ?, flapping_window_seconds = ?, flapping_threshold = ?,
                switch_port_id = ?, status = 'ACTIVE', updated_at = now()
            where device_port_id = ? and status = 'ACTIVE'
            """,
            policyName,
            portRole,
            macPolicy,
            macLimit,
            lostGraceSeconds,
            flappingWindowSeconds,
            flappingThreshold,
            switchPortId,
            devicePortId
        );
        if (updated == 0) {
            jdbcTemplate.update(
                """
                insert into nms_mac_policies(
                    device_port_id, switch_port_id, policy_name, port_role, mac_policy, mac_limit,
                    lost_grace_seconds, flapping_window_seconds, flapping_threshold, status
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')
                """,
                devicePortId,
                switchPortId,
                policyName,
                portRole,
                macPolicy,
                macLimit,
                lostGraceSeconds,
                flappingWindowSeconds,
                flappingThreshold
            );
        }
        Map<String, Object> result = jdbcTemplate.queryForMap(
            """
            select p.*, port.port_id, port.port_name,
                   coalesce(sp.if_name, port.port_name) as if_name,
                   device.device_id as switch_name
            from nms_mac_policies p
            join ports port on port.id = p.device_port_id
            join devices device on device.id = port.device_id
            left join nms_switch_ports sp on sp.id = p.switch_port_id
            where p.device_port_id = ? and p.status = 'ACTIVE'
            order by p.updated_at desc, p.id desc
            limit 1
            """,
            devicePortId
        );
        auditService.log(
            operator == null || operator.isBlank() ? "system" : operator,
            "MAC_POLICY_UPSERT",
            "DEVICE_PORT",
            devicePortId,
            result,
            "SUCCESS",
            "MAC 监控策略已保存"
        );
        return result;
    }

    @Transactional
    public Map<String, Object> closeEvent(Long eventId, String operator) {
        if (eventId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC 事件 ID 不能为空");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            update nms_mac_events
            set status = 'CLOSED',
                closed_at = now(),
                detail_json = coalesce(detail_json, '{}'::jsonb) || jsonb_build_object('closed_by', ?, 'closed_at', now()),
                updated_at = now()
            where id = ? and status not in ('CLOSED', 'RECOVERED')
            returning *
            """,
            operator == null || operator.isBlank() ? "system" : operator,
            eventId
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "MAC 事件不存在或已关闭");
        }
        Map<String, Object> result = rows.get(0);
        auditService.log(
            operator == null || operator.isBlank() ? "system" : operator,
            "MAC_EVENT_CLOSE",
            "MAC_EVENT",
            eventId,
            Map.of("eventId", eventId),
            "SUCCESS",
            "MAC 事件已关闭"
        );
        return result;
    }

    @Scheduled(fixedDelayString = "${app.nms.mac-monitor.fixed-delay-ms:180000}")
    public void scheduledAnalyze() {
        analyzeRecentSnapshots();
    }

    private List<Map<String, Object>> recentEvents() {
        return jdbcTemplate.queryForList(
            """
            select e.*, sp.if_name, sw.switch_name,
                   ip.code as info_point_code,
                   profile.mac_address as expected_mac
            from nms_mac_events e
            left join nms_switch_ports sp on sp.id = e.switch_port_id
            left join nms_switches sw on sw.id = sp.switch_id
            left join planned_port_links link on link.id = nullif(e.detail_json->>'planned_link_id', '')::bigint
            left join info_points ip on ip.id = link.info_point_id
            left join info_point_profiles profile on profile.info_point_id = ip.id
            order by e.event_time desc
            limit 20
            """
        );
    }

    private int insertOverLimitEvents() {
        return jdbcTemplate.update(
            withCurrentData() +
            """
            , counts as (
                select p.planned_link_id, p.switch_port_id, p.mac_limit,
                       count(distinct o.normalized_mac) as mac_count,
                       min(o.mac_address) as sample_mac
                from planned p
                join observations o on o.switch_port_id = p.switch_port_id
                where p.port_role <> 'UPLINK'
                group by p.planned_link_id, p.switch_port_id, p.mac_limit
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, event_type, mac_address, message, status, severity, detail_json
            )
            select max(o.customer_id), c.switch_port_id, 'MAC_OVER_LIMIT', min(o.mac_address),
                   '规划接入口最近 30 分钟 MAC 数超过策略上限：' || c.mac_count || '/' || c.mac_limit,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', c.planned_link_id, 'mac_count', c.mac_count, 'mac_limit', c.mac_limit)
            from counts c
            join observations o on o.switch_port_id = c.switch_port_id
                where c.mac_count > c.mac_limit
              and not exists (
                  select 1 from nms_mac_events e
                  where e.switch_port_id = c.switch_port_id
                    and e.event_type = 'MAC_OVER_LIMIT'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            group by c.planned_link_id, c.switch_port_id, c.mac_count, c.mac_limit
            """
        );
    }

    private int insertNewMacEvents() {
        return jdbcTemplate.update(
            withCurrentData() +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, event_type, mac_address, message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, 'MAC_NEW', o.mac_address,
                   '规划信息点端口发现未登记 MAC：' || o.mac_address,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'observed_at', o.snapshot_time)
            from observations o
            join planned p on p.switch_port_id = o.switch_port_id
            where p.port_role <> 'UPLINK' and p.expected_mac is null
              and not exists (
                  select 1 from nms_mac_events e
                where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = o.normalized_mac
                    and e.switch_port_id = o.switch_port_id
                    and e.event_type = 'MAC_NEW'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            """
        );
    }

    private int insertChangedEvents() {
        return jdbcTemplate.update(
            withCurrentData() +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, event_type, mac_address, message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, 'MAC_CHANGE', o.mac_address,
                   '登记 MAC 与信息点基线不一致：期望 ' || p.expected_mac || '，实际 ' || o.normalized_mac,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac, 'observed_at', o.snapshot_time)
            from observations o
            join planned p on p.switch_port_id = o.switch_port_id
            where p.expected_mac is not null and p.expected_mac <> o.normalized_mac
              and not exists (
                  select 1 from nms_mac_events e
                where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = o.normalized_mac
                    and e.switch_port_id = o.switch_port_id
                    and e.event_type = 'MAC_CHANGE'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            """
        );
    }

    private int insertMovedEvents() {
        return jdbcTemplate.update(
            withCurrentData() +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, p.switch_port_id, 'MAC_MOVED', o.mac_address,
                   '登记 MAC 出现在规划基线之外的交换机端口',
                   'OPEN', 'danger',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac, 'observed_at', o.snapshot_time)
            from observations o
            join planned p on p.expected_mac = o.normalized_mac
            where o.switch_port_id <> p.switch_port_id
              and not exists (
                  select 1 from nms_mac_events e
                where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = o.normalized_mac
                    and e.switch_port_id = o.switch_port_id
                    and e.event_type = 'MAC_MOVED'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            """
        );
    }

    private int insertDriftEvents() {
        return jdbcTemplate.update(
            """
            with observations as (
                select distinct on (regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id)
                       s.customer_id, s.switch_port_id, s.mac_address,
                       regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac, s.snapshot_time
                from nms_mac_snapshots s
                where s.snapshot_time > now() - interval '30 minutes'
                order by regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id, s.snapshot_time desc, s.id desc
            ), drift as (
                select normalized_mac, min(mac_address) as mac_address,
                       max(customer_id) as customer_id,
                       min(switch_port_id) as previous_switch_port_id,
                       max(switch_port_id) as switch_port_id,
                       jsonb_agg(distinct switch_port_id) as switch_port_ids
                from observations
                group by normalized_mac
                having count(distinct switch_port_id) > 1
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select d.customer_id, d.switch_port_id, d.previous_switch_port_id, 'MAC_DRIFT', d.mac_address,
                   '同一 MAC 在多个交换机端口出现', 'OPEN', 'danger',
                   jsonb_build_object('switch_port_ids', d.switch_port_ids)
            from drift d
            where not exists (
                select 1 from nms_mac_events e
                where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = d.normalized_mac
                  and e.event_type = 'MAC_DRIFT'
                  and e.status not in ('CLOSED', 'RECOVERED')
            )
            """
        );
    }

    private int insertFlappingEvents() {
        return jdbcTemplate.update(
            """
            with flapping as (
                select regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac,
                       max(s.customer_id) as customer_id,
                       max(s.switch_port_id) as switch_port_id,
                       min(s.switch_port_id) as previous_switch_port_id,
                       min(s.mac_address) as mac_address,
                       count(*) as observation_count,
                       count(distinct s.switch_port_id) as port_count
                from nms_mac_snapshots s
                where s.snapshot_time > now() - interval '5 minutes'
                group by regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g')
                having count(*) >= 5 and count(distinct s.switch_port_id) > 1
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select f.customer_id, f.switch_port_id, f.previous_switch_port_id, 'MAC_FLAPPING',
                   f.mac_address, 'MAC 在 5 分钟内重复出现在多个交换机端口', 'OPEN', 'danger',
                   jsonb_build_object('observation_count', f.observation_count, 'port_count', f.port_count)
            from flapping f
            where not exists (
                   select 1 from nms_mac_events e
                   where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = f.normalized_mac
                     and e.event_type = 'MAC_FLAPPING'
                     and e.status not in ('CLOSED', 'RECOVERED')
               )
            """
        );
    }

    private int insertLostEvents() {
        return jdbcTemplate.update(
            withCurrentData() +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, event_type, mac_address, message, status, severity, detail_json
            )
            select p.customer_id, p.switch_port_id, 'MAC_LOST', p.expected_mac,
                   '信息点基线 MAC 最近 30 分钟未被已在线交换机观测到',
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac)
            from planned p
            where p.expected_mac is not null
              and p.switch_online_status = 'ONLINE'
              and p.switch_last_poll_time > now() - interval '30 minutes'
              and not exists (
                  select 1 from observations o
                  where o.normalized_mac = p.expected_mac
              )
              and not exists (
                  select 1 from nms_mac_events e
                  where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = p.expected_mac
                    and e.switch_port_id = p.switch_port_id
                    and e.event_type = 'MAC_LOST'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            """
        );
    }

    private int recoverResolvedEvents() {
        return jdbcTemplate.update(
            """
            update nms_mac_events e
            set status = 'RECOVERED',
                closed_at = now(),
                detail_json = coalesce(e.detail_json, '{}'::jsonb) || jsonb_build_object('recovered_at', now()),
                updated_at = now()
            where e.status not in ('CLOSED', 'RECOVERED')
              and (
                (e.event_type in ('MAC_NEW', 'MAC_CHANGE', 'MAC_MOVED') and not exists (
                    select 1 from nms_mac_snapshots s
                    where regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                      and s.switch_port_id = e.switch_port_id
                      and s.snapshot_time > now() - interval '30 minutes'
                ))
                or (e.event_type = 'MAC_CHANGE' and exists (
                    select 1
                    from planned_port_links link
                    join ports switch_port on switch_port.id = link.port_a_id
                    join nms_switch_ports nsp on nsp.device_port_id = switch_port.id
                    join info_point_profiles profile on profile.info_point_id = link.info_point_id
                    where link.status = 'ACTIVE' and nsp.id = e.switch_port_id
                      and regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                ))
                or (e.event_type = 'MAC_LOST' and exists (
                    select 1 from nms_mac_snapshots s
                    where regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                      and s.switch_port_id = e.switch_port_id
                      and s.snapshot_time > now() - interval '30 minutes'
                ))
                or (e.event_type in ('MAC_DRIFT', 'MAC_FLAPPING') and not exists (
                    select 1 from nms_mac_snapshots s1
                    join nms_mac_snapshots s2
                      on regexp_replace(upper(trim(s2.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(s1.mac_address)), '[:.-]', '', 'g')
                     and s2.switch_port_id <> s1.switch_port_id
                     and s2.snapshot_time > now() - interval '30 minutes'
                    where regexp_replace(upper(trim(s1.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                      and s1.snapshot_time > now() - interval '30 minutes'
                ))
                or (e.event_type = 'MAC_OVER_LIMIT' and not exists (
                    select 1
                    from nms_mac_snapshots s
                    join nms_switch_ports observed on observed.id = s.switch_port_id
                    left join lateral (
                        select policy_row.mac_limit, policy_row.port_role
                        from nms_mac_policies policy_row
                        where policy_row.device_port_id = observed.device_port_id
                          and policy_row.status = 'ACTIVE'
                        order by policy_row.updated_at desc, policy_row.id desc
                        limit 1
                    ) policy on true
                    where s.switch_port_id = e.switch_port_id
                      and coalesce(policy.port_role, 'NORMAL_TERMINAL') <> 'UPLINK'
                      and s.snapshot_time > now() - interval '30 minutes'
                    group by s.switch_port_id, coalesce(policy.mac_limit, 1), coalesce(policy.port_role, 'NORMAL_TERMINAL')
                    having count(distinct regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g')) > coalesce(policy.mac_limit, 1)
                ))
              )
            """
        );
    }

    private String withCurrentData() {
        return """
            with observations as (
                select distinct on (regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id)
                       s.customer_id, s.switch_port_id, s.mac_address,
                       regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac, s.snapshot_time
                from nms_mac_snapshots s
                where s.snapshot_time > now() - interval '30 minutes'
                order by regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id, s.snapshot_time desc, s.id desc
            ), planned as (
                select link.id as planned_link_id, link.info_point_id,
                       nsp.id as switch_port_id, nsp.switch_id,
                       max(sw.customer_id) as customer_id,
                       regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') as expected_mac,
                       coalesce(policy.mac_limit, 1) as mac_limit,
                       coalesce(policy.port_role, 'NORMAL_TERMINAL') as port_role,
                       sw.online_status as switch_online_status,
                       sw.last_poll_time as switch_last_poll_time
                from planned_port_links link
                join ports switch_port on switch_port.id = link.port_a_id
                join devices switch_device on switch_device.id = switch_port.device_id
                join nms_switches sw on sw.device_id = switch_device.id
                join nms_switch_ports nsp on nsp.switch_id = sw.id and nsp.device_port_id = switch_port.id
                left join info_point_profiles profile on profile.info_point_id = link.info_point_id
                left join lateral (
                    select policy_row.mac_limit, policy_row.port_role
                    from nms_mac_policies policy_row
                    where policy_row.device_port_id = switch_port.id and policy_row.status = 'ACTIVE'
                    order by policy_row.updated_at desc, policy_row.id desc
                    limit 1
                ) policy on true
                where link.status = 'ACTIVE'
                group by link.id, link.info_point_id, nsp.id, nsp.switch_id,
                         regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g'),
                         coalesce(policy.mac_limit, 1), coalesce(policy.port_role, 'NORMAL_TERMINAL'),
                         sw.online_status, sw.last_poll_time
            )
            """;
    }

    private Long countRecentSnapshots() {
        Long count = jdbcTemplate.queryForObject(
            "select count(*) from nms_mac_snapshots where snapshot_time > now() - interval '30 minutes'",
            Long.class
        );
        return count == null ? 0L : count;
    }

    private long value(Long count) {
        return count == null ? 0L : count;
    }

    private Long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数值参数不合法");
        }
    }

    private Integer integer(Object value, int fallback) {
        Long number = value == null || String.valueOf(value).isBlank() ? null : number(value);
        if (number == null) {
            return fallback;
        }
        if (number > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数值参数过大");
        }
        return number.intValue();
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }
}
