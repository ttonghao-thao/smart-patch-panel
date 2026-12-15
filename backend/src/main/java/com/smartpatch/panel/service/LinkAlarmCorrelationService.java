package com.smartpatch.panel.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LinkAlarmCorrelationService {
    private final JdbcTemplate jdbc;
    private final MonitorAlerts alerts;

    static String primary(String diagnosis) {
        return switch (diagnosis) {
            case "DISCONNECTED_DOWN" -> "物理跳线断开";
            case "SUSPECTED_SWITCH_PORT_MOVE" -> "疑似交换机侧改线，请现场确认后在机柜管理变更";
            case "LINK_QUALITY" -> "链路质量异常，建议检查接头并按需执行 VCT";
            default -> null;
        };
    }

    void evaluate() {
        for (var row : jdbc.queryForList("""
            with signals as (
                select h.*,s.kind,s.problem,s.restored from link_health_states h
                join planned_port_links l on l.id=h.planned_link_id and l.updated_at=h.plan_version and l.status='ACTIVE'
                cross join lateral (values
                    ('DISCONNECTED_DOWN',evidence->>'diagnosis'='DISCONNECTED_DOWN',
                        evidence->>'business'='UP' and evidence->>'rfid'='CORRECT'),
                    ('SUSPECTED_SWITCH_PORT_MOVE',evidence->>'diagnosis'='SUSPECTED_SWITCH_PORT_MOVE',
                        evidence->>'business'='UP' and (l.port_b_id is null or evidence->>'rfid'='CORRECT')
                            and evidence->>'terminal'='MATCH'),
                    ('LINK_QUALITY',evidence->>'quality'='DEGRADED',evidence->>'quality'='NORMAL')
                ) s(kind,problem,restored)
                where computed_at=now()
            )
            select s.planned_link_id,s.kind,s.problem,s.evidence->>'mac_event_id' as mac_event_id,
                s.evidence->>'uid' as uid,s.evidence->>'expected_mac' as expected_mac,
                s.evidence->>'switch_id' as switch_id,s.evidence->>'port_a_id' as device_port_id,
                s.evidence->>'rfid' as panel_status,s.evidence->>'switch_port_id' as switch_port_id,s.evidence->>'candidates' as candidates,
                s.evidence->>'lost_event_id' as lost_event_id,s.evidence->>'last_poll_time' as sampled_at,
                s.evidence->>'panel_observed_at' as panel_observed_at,s.evidence->>'speed_mbps' as speed_mbps,
                s.evidence->>'crc_delta' as crc_delta,
                s.evidence->>'location' as location,s.kind||':'||s.planned_link_id||':'||s.plan_version as alert_key
            from signals s left join alerts a on a.merge_key=s.kind||':'||s.planned_link_id||':'||s.plan_version
                and a.lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            where s.problem or (s.restored and a.id is not null
                and (s.evidence->>'last_poll_time')::timestamp>a.first_seen_at
                and (s.kind='LINK_QUALITY' or (s.evidence->>'panel_observed_at')::timestamp>a.first_seen_at))
            """)) {
            String kind = (String)row.get("kind");
            boolean problem = Boolean.TRUE.equals(row.get("problem"));
            long id = ((Number)row.get("planned_link_id")).longValue();
            alerts.observe((String)row.get("alert_key"),problem ? kind : null,false,"PLANNED_LINK",id,
                primary(kind),problem ? String.valueOf(row.get("location")) : "新采集及相应核验已确认恢复",row);
        }
        // Reconcile children that arrived before the parent. Never transition a child on its parent's behalf.
        jdbc.update("""
            update alerts a set parent_alert_id=r.parent_id from link_alarm_relations r
            where r.child_id=a.id and a.parent_alert_id is distinct from r.parent_id
            """);
    }
}
