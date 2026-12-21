package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.time.LocalDate;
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
     * Events are traceable to planned_port_links and the information-point MAC
     * profile. Legacy relation inference is intentionally not consulted.
     */
    @Transactional
    public Map<String, Object> analyzeRecentSnapshots() {
        return analyzeRecentSnapshots("system");
    }

    @Transactional
    public Map<String, Object> analyzeRecentSnapshots(String operator) {
        long started = System.currentTimeMillis();
        jdbcTemplate.queryForList("select pg_advisory_xact_lock(830021905)");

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
            "select count(distinct (customer_id,network_scope,vlan_id,case when mib_context is not null and (customer_id is null or network_scope='' or vlan_id is null) then switch_id end,regexp_replace(upper(trim(mac_address)), '[:.-]', '', 'g'))) from nms_mac_snapshots where snapshot_time > now() - interval '30 minutes'",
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
        result.put("latestCollectionAt", jdbcTemplate.queryForObject(
            "select max(last_successful_poll_at) from nms_switches", Object.class));
        result.put("windowMinutes", 30);
        result.put("recentEvents", recentEvents());
        return result;
    }

    private static final String EVENT_SOURCE = """
        from nms_mac_events e
        left join lateral (
            select min(s.switch_id) as switch_id, min(s.device_port_id) as device_port_id,
                   min(s.switch_port_id) as switch_port_id
            from nms_mac_snapshots s
            where e.switch_port_id is null and e.device_port_id is null
              and (e.switch_id is null or s.switch_id = e.switch_id)
              and s.customer_id is not distinct from e.customer_id
              and regexp_replace(upper(btrim(s.mac_address)), '[:.-]', '', 'g')
                  = regexp_replace(upper(btrim(e.mac_address)), '[:.-]', '', 'g')
              and (s.id = mac_context_id(e.detail_json->>'snapshot_id')
                   or (e.detail_json->>'snapshot_id' is null and e.detail_json->>'observed_at' is not null
                       and to_jsonb(s.snapshot_time) = e.detail_json->'observed_at'))
            having count(*) = 1
        ) evidence on true
        left join nms_switch_ports sp on sp.id = coalesce(e.switch_port_id, evidence.switch_port_id)
            and (e.switch_id is null or sp.switch_id = e.switch_id)
        left join planned_port_links link on link.id = mac_context_id(e.detail_json->>'planned_link_id')
        left join ports port on port.id = coalesce(e.device_port_id, evidence.device_port_id, sp.device_port_id,
            case when e.event_type in ('MAC_NEW','MAC_CHANGE','MAC_LOST','MAC_OVER_LIMIT')
                 then link.port_a_id end)
        left join nms_switches sw on sw.id = coalesce(e.switch_id, evidence.switch_id, sp.switch_id,
            (select id from nms_switches where device_id = port.device_id))
        left join devices asset on asset.id = port.device_id and asset.device_type = 'SWITCH' and sw.id is null
        left join info_points ip on ip.id = coalesce(mac_context_id(e.detail_json->>'info_point_id'), link.info_point_id)
        left join lateral (
            select id from alerts where source_type = 'MAC_EVENT' and source_id = e.id order by id desc limit 1
        ) alert on true
        """;
    private static final String EVENT_FIELDS = """
        e.id, e.customer_id, e.switch_port_id, e.previous_switch_port_id, e.event_type, e.mac_address,
        e.message, e.event_time, e.status, e.severity, e.closed_at, e.detail_json, e.created_at, e.updated_at,
        sp.if_name, sw.id as switch_id, coalesce(e.detail_json->>'switch_name', sw.switch_name, asset.device_id) as switch_name,
        case when port.device_id = sw.device_id then port.id end as device_port_id,
        coalesce(e.detail_json->>'port_name', case when port.device_id = sw.device_id or asset.id is not null then port.port_name end, sp.if_name) as port_name,
        coalesce(e.detail_json->>'info_point_code', ip.code) as info_point_code,
        ip.id as info_point_id, ip.room_id, ip.floor_id, alert.id as alert_id, e.detail_json->>'expected_mac' as expected_mac
        """;

    public Map<String, Object> timeline(String macAddress, String eventType, String status, int limit) {
        return pageEvents(macAddress, eventType, status, null, null, null, null, 1, limit);
    }

    public Map<String, Object> timeline(String macAddress, int limit) {
        return timeline(macAddress, null, null, limit);
    }

    public Map<String, Object> pageEvents(String macAddress, String eventType, String status, Long switchId,
                                          Long devicePortId, LocalDate from, LocalDate to, int current, int size) {
        return new OperationsQuery()
            .contains(OperationsQuery.macExpression("e.mac_address"), OperationsQuery.normalizedMac(macAddress))
            .equal("e.event_type", text(eventType, "").toUpperCase(java.util.Locale.ROOT))
            .equal("e.status", text(status, "").toUpperCase(java.util.Locale.ROOT)).equal("sw.id", switchId)
            .equal("case when port.device_id = sw.device_id then port.id end", devicePortId).dates("e.event_time", from, to)
            .page(jdbcTemplate, EVENT_FIELDS, EVENT_SOURCE, "e.event_time desc, e.id desc", current, size, 200);
    }

    public Map<String, Object> event(Long id) {
        return jdbcTemplate.queryForList("select " + EVENT_FIELDS + EVENT_SOURCE + " where e.id = ?", id)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "MAC 事件不存在"));
    }

    public Map<String, Object> terminal(String macAddress, int current, int size) {
        String mac = OperationsQuery.normalizedMac(macAddress);
        if (!mac.matches("[0-9A-F]{12}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入完整的 12 位十六进制 MAC 地址");
        }
        return new OperationsQuery().equal("observed.normalized_mac", mac).page(jdbcTemplate, "observed.*", """
            from (
                select distinct on (regexp_replace(upper(btrim(s.mac_address)), '[:.-]', '', 'g'),
                                    s.switch_id, s.switch_port_id, s.device_port_id, s.network_scope, s.vlan_id)
                       regexp_replace(upper(btrim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac,
                       s.id, s.mac_address, s.snapshot_time, s.source, s.switch_id, s.switch_port_id, s.vlan_id, s.scan_job_id,
                       sw.mgmt_ip switch_mgmt_ip,s.endpoint_ips,s.ip_conflict,s.network_scope,s.vlan_candidates,s.fdb_status,s.evidence,
                       sw.switch_name, port.id as device_port_id, port.port_name, sp.if_name,
                       (sw.online_status = 'ONLINE' and sw.collection_status='COMPLETE' and sw.last_successful_poll_at = s.snapshot_time
                          and sw.last_poll_time=s.snapshot_time and s.snapshot_time<=now()
                          and s.snapshot_time > now()-make_interval(secs=>2*coalesce(sw.poll_seconds,300))
                          and (s.mib_context is null or s.fdb_status=3)) as current_observation
                from mib_endpoint_evidence s
                join nms_switches sw on sw.id = s.switch_id
                left join nms_switch_ports sp on sp.id = s.switch_port_id and sp.switch_id = s.switch_id
                left join ports port on port.id = s.device_port_id and port.device_id = sw.device_id
                order by normalized_mac, s.switch_id, s.switch_port_id, s.device_port_id, s.network_scope, s.vlan_id, s.snapshot_time desc, s.id desc
            ) observed
            """, "observed.snapshot_time desc, observed.id desc", current, size, 100);
    }

    public Map<String, Object> pagePolicies(int current, int size, Long switchId, Long deviceId, String role, String status) {
        return new OperationsQuery().equal("sw.id", switchId).equal("device.id", deviceId)
            .equal("p.port_role", role).equal("p.status", status)
            .page(jdbcTemplate, """
                p.id, p.device_port_id, p.policy_name, p.port_role, p.mac_policy, p.mac_limit, p.lost_grace_seconds,
                p.flapping_window_seconds, p.flapping_threshold, p.important, p.baseline_mbps, p.status, p.updated_at, port.port_id, port.port_name,
                observed.id as switch_port_id, coalesce(observed.if_name, port.port_name) as if_name,
                device.id as device_id, coalesce(sw.switch_name, device.device_id) as switch_name, sw.id as switch_id
                """, """
                from nms_mac_policies p left join ports port on port.id = p.device_port_id
                left join devices device on device.id = port.device_id
                left join nms_switches sw on sw.device_id = device.id
                left join nms_switch_ports observed on observed.switch_id = sw.id and observed.device_port_id = port.id
                    and observed.status <> 'STALE'
                """, "p.id desc", current, size, 500);
    }

    @Transactional
    public Map<String, Object> setPolicyStatus(Long id, String nextStatus, String operator) {
        if (!List.of("ACTIVE", "INACTIVE").contains(nextStatus == null ? "" : nextStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "策略状态必须为 ACTIVE 或 INACTIVE");
        }
        var policies = jdbcTemplate.queryForList("select device_port_id from nms_mac_policies where id = ?", id);
        if (policies.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "端口策略不存在");
        }
        Long portId = number(policies.get(0).get("device_port_id"));
        if (portId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "策略没有有效的配置端口，请重新建立策略");
        }
        jdbcTemplate.queryForList("select id from ports where id = ? for update", portId);
        int changed = jdbcTemplate.update("""
            update nms_mac_policies p set status = ?, updated_at = now()
            where p.id = ? and (? = 'INACTIVE' or (
                exists (select 1 from ports port join devices d on d.id = port.device_id
                        where port.id = p.device_port_id and d.status = 'ACTIVE' and d.device_type = 'SWITCH')
                and not exists (select 1 from nms_mac_policies other where other.id <> p.id
                    and other.device_port_id = p.device_port_id and other.status = 'ACTIVE')
            ))
            """, nextStatus, id, nextStatus);
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "配置端口已不可用或已有启用策略");
        }
        var result = Map.<String, Object>of("id", id, "status", nextStatus);
        auditService.log(operator, "MAC_POLICY_STATUS", "DEVICE_PORT", portId, result, "SUCCESS", "MAC 策略状态已更新");
        return result;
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
        if (!List.of("NORMAL_TERMINAL", "AP_BRIDGE", "UPLINK", "PRINTER", "CAMERA", "ACCESS_CONTROL",
            "IP_PHONE", "AP_TUNNEL", "DOWNSTREAM", "VIRTUAL", "RESERVED", "UNKNOWN").contains(portRole)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的端口角色");
        }
        String macPolicy = text(request.get("macPolicy"), "STRICT_SINGLE").toUpperCase();
        if (!List.of("STRICT_SINGLE", "AP_BRIDGE", "MULTI_LIMIT").contains(macPolicy)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的 MAC 策略");
        }
        if ("MULTI_LIMIT".equals(macPolicy) && !List.of("IP_PHONE","DOWNSTREAM","AP_BRIDGE","VIRTUAL").contains(portRole))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"数量限制仅适用于 IP 电话、下级交换机、桥接 AP 或虚拟化角色");
        Integer lostGraceSeconds = integer(request.get("lostGraceSeconds"), 180);
        Integer flappingWindowSeconds = integer(request.get("flappingWindowSeconds"), 300);
        Integer flappingThreshold = integer(request.get("flappingThreshold"), 5);
        if (lostGraceSeconds < 30 || lostGraceSeconds > 86400 || flappingWindowSeconds < 60
            || flappingWindowSeconds > 86400 || flappingThreshold < 2 || flappingThreshold > 4096) {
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
        jdbcTemplate.queryForList("select id from ports where id = ? for update", devicePortId);
        Long switchPortId = number(portRows.get(0).get("switch_port_id"));
        String policyName = text(request.get("policyName"), "端口 MAC 监控策略");
        if (policyName.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "策略名称最多 128 个字符");
        }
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
        if (request.containsKey("baselineMbps") || request.containsKey("important")) {
            int baseline = integer(request.get("baselineMbps"),0);
            if (baseline<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"速率基线不能为负");
            jdbcTemplate.update("""
                update nms_mac_policies set baseline_mbps=case when ? then nullif(?,0) else baseline_mbps end,
                    important=case when ? then ? else important end where device_port_id=? and status='ACTIVE'
                """,request.containsKey("baselineMbps"),baseline,request.containsKey("important"),
                Boolean.TRUE.equals(request.get("important")),devicePortId);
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

    @Transactional
    @Scheduled(scheduler="switchScheduler",fixedDelayString = "${app.nms.mac-monitor.fixed-delay-ms:180000}")
    public void scheduledAnalyze() {
        analyzeRecentSnapshots();
    }

    private List<Map<String, Object>> recentEvents() {
        return jdbcTemplate.queryForList("select " + EVENT_FIELDS + EVENT_SOURCE + " order by e.event_time desc, e.id desc limit 20");
    }

    private int insertOverLimitEvents() {
        return jdbcTemplate.update(
            withCurrentData(true) +
            """
            , counts as (
                select p.planned_link_id, p.switch_port_id, p.mac_limit,
                       max(o.customer_id) customer_id, max(o.device_port_id) device_port_id, max(o.switch_id) switch_id,
                       count(distinct o.normalized_mac) as mac_count,
                       min(o.mac_address) as sample_mac
                from planned p
                join observations o on o.switch_port_id = p.switch_port_id
                where (p.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') or p.mac_policy='MULTI_LIMIT')
                  and (o.mib_context is null or (o.customer_id is not null and o.network_scope<>'' and o.vlan_id is not null
                      and substring(o.normalized_mac,2,1) in ('0','4','8','C')))
                  and exists (
                    select 1 from nms_mac_snapshots prev where prev.switch_port_id=p.switch_port_id
                      and prev.device_port_id=p.device_port_id and prev.snapshot_time>p.planned_at
                      and prev.snapshot_time=p.previous_poll
                      and (prev.mib_context is null or (prev.fdb_status=3 and prev.customer_id=o.customer_id
                          and prev.network_scope=o.network_scope and prev.vlan_id=o.vlan_id
                          and substring(prev.mac_address,2,1) in ('0','4','8','C')))
                    group by prev.switch_port_id having count(distinct prev.mac_address)>p.mac_limit
                )
                group by p.planned_link_id, p.switch_port_id, p.mac_limit, o.network_scope, o.vlan_id
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, event_type, mac_address, message, status, severity, detail_json
            )
            select max(c.customer_id), c.switch_port_id, max(c.device_port_id), max(c.switch_id), 'MAC_OVER_LIMIT',
                   (array_agg(c.sample_mac order by c.mac_count desc,c.sample_mac))[1],
                   '疑似私接，连续两次有效观测 MAC 超限，需核对邻居和跳线：' || max(c.mac_count) || '/' || c.mac_limit,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', c.planned_link_id, 'mac_count', max(c.mac_count), 'mac_limit', c.mac_limit)
            from counts c
            where c.mac_count > c.mac_limit
              and not exists (
                  select 1 from nms_mac_events e
                  where e.switch_port_id = c.switch_port_id
                    and e.event_type = 'MAC_OVER_LIMIT'
                    and e.status not in ('CLOSED', 'RECOVERED')
              )
            group by c.planned_link_id, c.switch_port_id, c.mac_limit
            """
        );
    }

    private int insertNewMacEvents() {
        return jdbcTemplate.update(
            withCurrentData(false) +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, event_type, mac_address, message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, o.device_port_id, o.switch_id, 'MAC_NEW', o.mac_address,
                   '规划信息点端口发现未登记 MAC：' || o.mac_address,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'observed_at', o.snapshot_time, 'snapshot_id', o.id)
            from observations o
            join planned p on p.switch_port_id = o.switch_port_id
            where (o.mib_context is null or substring(o.normalized_mac,2,1) in ('0','4','8','C'))
              and p.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') and p.expected_mac is null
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
            withCurrentData(false) +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, event_type, mac_address, message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, o.device_port_id, o.switch_id, 'MAC_CHANGE', o.mac_address,
                   '登记 MAC 与信息点基线不一致：期望 ' || p.expected_mac || '，实际 ' || o.normalized_mac,
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac, 'observed_at', o.snapshot_time, 'snapshot_id', o.id)
            from observations o
            join planned p on p.switch_port_id = o.switch_port_id
            where (o.mib_context is null or substring(o.normalized_mac,2,1) in ('0','4','8','C'))
              and p.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') and p.expected_mac is not null and p.expected_mac <> o.normalized_mac
              and exists (select 1 from nms_mac_snapshots prev where prev.device_port_id=p.device_port_id
                  and prev.switch_port_id=p.switch_port_id and prev.snapshot_time=p.previous_poll and prev.snapshot_time>p.planned_at
                  and prev.network_scope is not distinct from o.network_scope and prev.vlan_id is not distinct from o.vlan_id
                  and regexp_replace(upper(trim(prev.mac_address)), '[:.-]', '', 'g')=o.normalized_mac)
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
            withCurrentData(false) +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select o.customer_id, o.switch_port_id, o.device_port_id, o.switch_id, p.switch_port_id, 'MAC_MOVED', o.mac_address,
                   '登记 MAC 出现在规划基线之外的交换机端口',
                   'OPEN', 'danger',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac, 'observed_at', o.snapshot_time, 'snapshot_id', o.id)
            from observations o
            join planned p on p.expected_mac = o.normalized_mac
            where p.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') and o.switch_port_id <> p.switch_port_id
              and p.customer_id is not distinct from o.customer_id
              and (o.mib_context is null or (o.customer_id is not null and o.network_scope<>''
                and substring(o.normalized_mac,2,1) in ('0','4','8','C')
                and exists(select 1 from nms_mac_snapshots base where base.device_port_id=p.device_port_id
                   and base.switch_id=p.switch_id and base.snapshot_time=p.previous_poll and base.vlan_id=o.vlan_id
                   and base.network_scope=o.network_scope and base.customer_id=o.customer_id and base.fdb_status=3
                   and regexp_replace(upper(base.mac_address),'[:.-]','','g')=o.normalized_mac)))
              and not exists(select 1 from planned authorized where authorized.switch_port_id=o.switch_port_id
                             and authorized.expected_mac=o.normalized_mac)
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
                select distinct on (regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id, s.vlan_id)
                       s.network_scope,s.vlan_id,s.id, s.customer_id, s.switch_port_id, s.switch_id, observed.device_port_id, s.mac_address,
                       regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac, s.snapshot_time
                from nms_mac_snapshots s
                join nms_switches live on live.id = s.switch_id and live.online_status = 'ONLINE' and live.collection_status in ('COMPLETE','PARTIAL') and live.last_poll_time=live.last_successful_poll_at
                   and live.last_successful_poll_at = s.snapshot_time
                   and (live.collection_status='COMPLETE' or exists(select 1 from switch_metrics cur
                       where cur.switch_id=live.id and cur.sampled_at=s.snapshot_time and cur.metrics->>'fdbComplete'='true'))
                join nms_switch_ports observed on observed.id = s.switch_port_id and observed.switch_id = s.switch_id
                   and observed.status <> 'STALE' and observed.device_port_id is not null
                   and mib_edge_sample(s.switch_id,s.snapshot_time,observed.if_index)
                   and (s.device_port_id = observed.device_port_id or s.device_port_id is null)
                where (s.mib_context is null or (s.customer_id is not null and s.network_scope<>'' and s.vlan_id is not null
                        and s.fdb_status=3 and substring(s.mac_address,2,1) in ('0','4','8','C')))
                  and s.snapshot_time > now() - interval '30 minutes'
                  and exists (
                      select 1 from nms_mac_policies policy where policy.device_port_id = observed.device_port_id
                        and policy.status = 'ACTIVE' and policy.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL')
                  )
                order by regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id, s.vlan_id, s.snapshot_time desc, s.id desc
            ), drift as (
                select normalized_mac,network_scope,vlan_id, min(mac_address) as mac_address,
                       max(customer_id) as customer_id,
                       min(switch_port_id) as previous_switch_port_id,
                       max(switch_port_id) as switch_port_id,
                       jsonb_agg(distinct switch_port_id) as switch_port_ids
                from observations
                group by customer_id,network_scope,normalized_mac,vlan_id
                having count(distinct switch_port_id) > 1
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select d.customer_id, d.switch_port_id, port.device_port_id, port.switch_id, d.previous_switch_port_id, 'MAC_DRIFT', d.mac_address,
                   '同一 MAC 在多个交换机端口出现', 'OPEN', 'danger',
                   jsonb_build_object('network_scope',d.network_scope,'switch_port_ids', d.switch_port_ids,'vlan_id',d.vlan_id)
            from drift d join nms_switch_ports port on port.id = d.switch_port_id
            where not exists (
                select 1 from nms_mac_events e
                where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = d.normalized_mac
                  and e.customer_id is not distinct from d.customer_id
                  and e.detail_json->>'vlan_id' is not distinct from d.vlan_id::text
                  and e.detail_json->>'network_scope' is not distinct from d.network_scope
                  and e.event_type = 'MAC_DRIFT'
                  and e.status not in ('CLOSED', 'RECOVERED')
            )
            """
        );
    }

    private int insertFlappingEvents() {
        return jdbcTemplate.update(
            """
            with samples as (
                select regexp_replace(upper(btrim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac,
                       s.network_scope, s.customer_id, s.vlan_id, s.switch_port_id, s.mac_address, s.snapshot_time,
                       coalesce(policy.flapping_window_seconds, 300) as window_seconds,
                       coalesce(policy.flapping_threshold, 5) as threshold
                from nms_mac_snapshots s
                join nms_switch_ports sp on sp.id = s.switch_port_id and sp.status <> 'STALE'
                    and sp.device_port_id is not null and (s.device_port_id is null or s.device_port_id = sp.device_port_id)
                join nms_switches sw on sw.id = s.switch_id and sw.id = sp.switch_id and sw.online_status = 'ONLINE' and sw.collection_status='COMPLETE'
                    and sw.last_successful_poll_at > now() - interval '30 minutes'
                join switch_metrics history on history.switch_id=s.switch_id and history.sampled_at=s.snapshot_time
                   and (not jsonb_exists(history.metrics,'partial') or history.metrics->>'fdbComplete'='true')
                   and mib_edge_sample(s.switch_id,s.snapshot_time,sp.if_index)
                   and coalesce((history.metrics->>'fdbComplete')::boolean,true)
                left join lateral (
                    select p.port_role, p.flapping_window_seconds, p.flapping_threshold
                    from nms_mac_policies p where p.device_port_id = sp.device_port_id and p.status = 'ACTIVE'
                    order by p.updated_at desc, p.id desc limit 1
                ) policy on true
                where (s.mib_context is null or (s.customer_id is not null and s.network_scope<>'' and s.vlan_id is not null
                        and s.fdb_status=3 and substring(s.mac_address,2,1) in ('0','4','8','C')))
                  and s.snapshot_time > now() - interval '1 day'
                  and s.snapshot_time > now() - make_interval(secs => coalesce(policy.flapping_window_seconds, 300))
                  and coalesce(policy.port_role, 'UNKNOWN') in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL')
            ), located as (
                -- Simultaneous sightings are drift evidence, not a sequence of moves.
                select customer_id,network_scope,vlan_id,normalized_mac,snapshot_time,min(mac_address) as mac_address,
                    max(threshold) as threshold,max(window_seconds) as window_seconds,
                    case when count(distinct switch_port_id)=1 then min(switch_port_id) end as switch_port_id
                from samples group by customer_id,network_scope,vlan_id,normalized_mac,snapshot_time
            ), transitions as (
                select *,lag(switch_port_id) over (partition by customer_id,network_scope,vlan_id,normalized_mac order by snapshot_time) as previous
                from located
            ), flapping as (
                select normalized_mac,customer_id,network_scope,vlan_id,max(window_seconds) as window_seconds,
                       (array_agg(switch_port_id order by snapshot_time desc))[1] as switch_port_id,
                       (array_agg(previous order by snapshot_time desc))[1] as previous_switch_port_id,
                       min(mac_address) as mac_address,count(*) as observation_count,
                       count(*) filter(where previous<>switch_port_id) as moves,
                       count(distinct switch_port_id) as port_count,
                       jsonb_agg(distinct switch_port_id) filter(where switch_port_id is not null) as switch_port_ids
                from transitions group by customer_id,network_scope,vlan_id,normalized_mac
                having count(*) filter(where previous<>switch_port_id) >= max(threshold)
            )
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, previous_switch_port_id, event_type, mac_address,
                message, status, severity, detail_json
            )
            select f.customer_id, f.switch_port_id, port.device_port_id, port.switch_id, f.previous_switch_port_id, 'MAC_FLAPPING',
                   f.mac_address, 'MAC 在策略窗口内重复出现在多个交换机端口', 'OPEN', 'danger',
                   jsonb_build_object('network_scope',f.network_scope,'moves',f.moves,'window_seconds',f.window_seconds,'vlan_id',f.vlan_id,'observation_count',f.observation_count, 'port_count', f.port_count, 'switch_port_ids', f.switch_port_ids)
            from flapping f join nms_switch_ports port on port.id = f.switch_port_id
            where not exists (
                   select 1 from nms_mac_events e
                   where regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g') = f.normalized_mac
                     and e.customer_id is not distinct from f.customer_id
                     and e.detail_json->>'vlan_id' is not distinct from f.vlan_id::text
                     and e.detail_json->>'network_scope' is not distinct from f.network_scope
                     and e.event_type = 'MAC_FLAPPING'
                     and e.status not in ('CLOSED', 'RECOVERED')
               )
            """
        );
    }

    private int insertLostEvents() {
        return jdbcTemplate.update(
            withCurrentData(false) +
            """
            insert into nms_mac_events(
                customer_id, switch_port_id, device_port_id, switch_id, event_type, mac_address, message, status, severity, detail_json
            )
            select p.customer_id, p.switch_port_id, p.device_port_id, p.switch_id, 'MAC_LOST', p.expected_mac,
                   '基线 MAC 持续未观测，可能为 FDB 老化，暂不判断终端离线',
                   'OPEN', 'warning',
                   jsonb_build_object('planned_link_id', p.planned_link_id, 'info_point_id', p.info_point_id,
                                      'expected_mac', p.expected_mac)
            from planned p
            where p.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') and p.expected_mac is not null
              and p.switch_online_status = 'ONLINE'
              and p.switch_last_poll_time > now() - interval '30 minutes'
              and p.previous_poll > p.planned_at and p.switch_last_poll_time > p.planned_at + make_interval(secs => p.lost_grace_seconds)
              and not exists (
                  select 1 from nms_mac_snapshots seen
                  where seen.switch_port_id = p.switch_port_id
                    and regexp_replace(upper(btrim(seen.mac_address)), '[:.-]', '', 'g') = p.expected_mac
                    and seen.snapshot_time >= least(p.previous_poll,p.switch_last_poll_time - make_interval(secs => p.lost_grace_seconds))
              )
              and not exists (
                  select 1 from observations o
                  where o.normalized_mac = p.expected_mac and o.customer_id is not distinct from p.customer_id and o.switch_id=p.switch_id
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
              and exists (
                  select 1 from nms_switch_ports observed join nms_switches sw on sw.id = observed.switch_id
                  where observed.id = e.switch_port_id and observed.status <> 'STALE'
                    and observed.device_port_id is not null and (e.device_port_id is null or observed.device_port_id = e.device_port_id)
                    and sw.online_status = 'ONLINE' and sw.collection_status='COMPLETE' and mib_edge_sample(sw.id,observed.last_poll_time,observed.if_index) and observed.last_poll_time = sw.last_successful_poll_at
                    and sw.last_successful_poll_at > greatest(e.event_time, now() - interval '30 minutes')
              )
              and (
                (e.event_type in ('MAC_NEW', 'MAC_CHANGE', 'MAC_MOVED') and not exists (
                    select 1 from nms_mac_snapshots s
                    where regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                      and s.switch_port_id = e.switch_port_id
                      and s.snapshot_time = (select last_poll_time from nms_switch_ports where id = e.switch_port_id)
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
                      and s.snapshot_time = (select last_poll_time from nms_switch_ports where id = e.switch_port_id)
                ))
                or (e.event_type in ('MAC_DRIFT', 'MAC_FLAPPING')
                    and (e.event_type<>'MAC_FLAPPING' or e.event_time + coalesce((e.detail_json->>'window_seconds')::int,300)*interval '1 second'
                         < (select last_poll_time from nms_switch_ports where id=e.switch_port_id))
                    and jsonb_typeof(e.detail_json->'switch_port_ids') = 'array'
                    and not exists (
                        select 1 from jsonb_array_elements_text(
                            case when jsonb_typeof(e.detail_json->'switch_port_ids') = 'array'
                                 then e.detail_json->'switch_port_ids' else '[]'::jsonb end
                        ) as evidence(id)
                        where not exists (
                            select 1 from nms_switch_ports p join nms_switches sw on sw.id = p.switch_id
                            where p.id::text = evidence.id and p.status <> 'STALE' and p.device_port_id is not null
                              and sw.online_status = 'ONLINE' and sw.collection_status='COMPLETE' and mib_edge_sample(sw.id,p.last_poll_time,p.if_index) and p.last_poll_time = sw.last_successful_poll_at
                              and sw.last_successful_poll_at > greatest(e.event_time, now() - interval '30 minutes')
                        )
                    ) and not exists (
                    select 1 from nms_mac_snapshots s1
                    join nms_mac_snapshots s2
                      on regexp_replace(upper(trim(s2.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(s1.mac_address)), '[:.-]', '', 'g')
                     and s2.switch_port_id <> s1.switch_port_id
                     and s2.customer_id is not distinct from s1.customer_id and s1.customer_id is not distinct from e.customer_id
                     and s2.network_scope is not distinct from s1.network_scope
                     and s1.network_scope is not distinct from e.detail_json->>'network_scope'
                     and s2.vlan_id is not distinct from s1.vlan_id
                     and s1.vlan_id::text is not distinct from e.detail_json->>'vlan_id'
                     and s2.snapshot_time = (select last_poll_time from nms_switch_ports where id = s2.switch_port_id)
                    where regexp_replace(upper(trim(s1.mac_address)), '[:.-]', '', 'g') = regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')
                      and s1.snapshot_time = (select last_poll_time from nms_switch_ports where id = s1.switch_port_id)
                ))
                or (e.event_type = 'MAC_OVER_LIMIT' and not exists (
                    select 1
                    from nms_mac_snapshots s
                    join nms_switch_ports observed on observed.id = s.switch_port_id
                    left join lateral (
                        select policy_row.mac_policy, policy_row.mac_limit, policy_row.port_role
                        from nms_mac_policies policy_row
                        where policy_row.device_port_id = observed.device_port_id
                          and policy_row.status = 'ACTIVE'
                        order by policy_row.updated_at desc, policy_row.id desc
                        limit 1
                    ) policy on true
                    where s.switch_port_id = e.switch_port_id
                      and (coalesce(policy.port_role, 'UNKNOWN') in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') or policy.mac_policy='MULTI_LIMIT')
                      and s.snapshot_time = observed.last_poll_time
                    group by s.switch_port_id, coalesce(policy.mac_limit, 1), coalesce(policy.port_role, 'UNKNOWN')
                    having count(distinct regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g')) > coalesce(policy.mac_limit, 1)
                ))
              )
            """
        );
    }

    private String withCurrentData(boolean limits) {
        return """
            with observations as (
                select distinct on (regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id%s)
                       s.network_scope,s.vlan_id,s.mib_context,s.id, s.customer_id, s.switch_port_id, s.switch_id, observed.device_port_id, s.mac_address,
                       regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g') as normalized_mac, s.snapshot_time
                from nms_mac_snapshots s
                join nms_switches live on live.id = s.switch_id and live.online_status = 'ONLINE' and live.collection_status in ('COMPLETE','PARTIAL') and live.last_poll_time=live.last_successful_poll_at
                   and live.last_successful_poll_at = s.snapshot_time
                   and (live.collection_status='COMPLETE' or exists(select 1 from switch_metrics cur
                       where cur.switch_id=live.id and cur.sampled_at=s.snapshot_time and cur.metrics->>'fdbComplete'='true'))
                join nms_switch_ports observed on observed.id = s.switch_port_id and observed.switch_id = s.switch_id
                   and observed.status <> 'STALE' and observed.device_port_id is not null
                   and mib_edge_sample(s.switch_id,s.snapshot_time,observed.if_index)
                   and (s.device_port_id = observed.device_port_id or s.device_port_id is null)
                where s.snapshot_time > now() - interval '30 minutes'
                  and exists (
                      select 1 from nms_mac_policies policy where policy.device_port_id = observed.device_port_id
                        and policy.status = 'ACTIVE' and (policy.port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL') %s)
                  )
                order by regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g'), s.switch_port_id%s, s.snapshot_time desc, s.id desc
            ), planned as (
                select link.id as planned_link_id, link.info_point_id,
                       nsp.id as switch_port_id, nsp.device_port_id, nsp.switch_id, link.updated_at as planned_at,
                       max(sw.customer_id) as customer_id,
                       regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') as expected_mac,
                       max(policy.mac_policy) as mac_policy, coalesce(policy.mac_limit, 1) as mac_limit,
                       coalesce(policy.lost_grace_seconds, 180) as lost_grace_seconds,
                       coalesce(policy.port_role, 'UNKNOWN') as port_role,
                       sw.online_status as switch_online_status,
                       sw.last_successful_poll_at as switch_last_poll_time,
                       (select max(m.sampled_at) from switch_metrics m where m.switch_id=nsp.switch_id
                        and m.sampled_at<sw.last_successful_poll_at and m.sampled_at>now()-interval '30 minutes'
                        and (not jsonb_exists(m.metrics,'partial') or m.metrics->>'fdbComplete'='true')
                        and mib_edge_sample(m.switch_id,m.sampled_at,nsp.if_index)
                        and not exists(select 1 from switch_metrics cur where cur.switch_id=m.switch_id
                            and cur.sampled_at=sw.last_successful_poll_at and ((cur.metrics->>'ticks')::bigint<(m.metrics->>'ticks')::bigint
                                or cur.metrics->>'agentChanged'='true' or cur.metrics->>'agentTimeReset'='true'))
                        and coalesce((m.metrics->>'fdbComplete')::boolean,true)
                        and m.metrics->'fdbRange' is not distinct from (select cur.metrics->'fdbRange'
                            from switch_metrics cur where cur.switch_id=nsp.switch_id and cur.sampled_at=sw.last_successful_poll_at limit 1)
                        and not exists(select 1 from switch_metrics gap where gap.switch_id=m.switch_id
                            and gap.sampled_at>m.sampled_at and gap.sampled_at<sw.last_successful_poll_at)) as previous_poll
                from planned_port_links link
                join ports switch_port on switch_port.id = link.port_a_id
                join devices switch_device on switch_device.id = switch_port.device_id
                join nms_switches sw on sw.device_id = switch_device.id
                join nms_switch_ports nsp on nsp.switch_id = sw.id and nsp.device_port_id = switch_port.id
                left join info_point_profiles profile on profile.info_point_id = link.info_point_id
                left join lateral (
                    select policy_row.mac_policy, policy_row.mac_limit, policy_row.port_role, policy_row.lost_grace_seconds
                    from nms_mac_policies policy_row
                    where policy_row.device_port_id = switch_port.id and policy_row.status = 'ACTIVE'
                    order by policy_row.updated_at desc, policy_row.id desc
                    limit 1
                ) policy on true
                where sw.collection_status='COMPLETE' and sw.online_status='ONLINE'
                    and sw.last_poll_time=sw.last_successful_poll_at
                    and sw.last_successful_poll_at between now()-make_interval(secs=>2*coalesce(sw.poll_seconds,300)) and now()
                    and mib_edge_sample(sw.id,nsp.last_poll_time,nsp.if_index) and link.status = 'ACTIVE' and nsp.status <> 'STALE' and nsp.last_poll_time = sw.last_successful_poll_at
                group by link.id, link.info_point_id, nsp.id, nsp.device_port_id, nsp.switch_id,
                         regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g'),
                         coalesce(policy.mac_limit, 1), coalesce(policy.port_role, 'UNKNOWN'), policy.lost_grace_seconds,
                         sw.online_status, sw.last_successful_poll_at
            )
            """.formatted(limits ? ", s.network_scope, s.vlan_id" : "",
                limits ? "or policy.mac_policy='MULTI_LIMIT'" : "", limits ? ", s.network_scope, s.vlan_id" : "");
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
