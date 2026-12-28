package com.smartpatch.panel.service;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LinkHealthService {
    private final JdbcTemplate jdbc;
    @Value("${app.nms.snmp.fixed-delay-ms:300000}") long period = 300000;
    @Value("${app.link-verification.panel-stale-after:5m}") Duration panelAge = Duration.ofMinutes(5);

    @Value("${app.nms.link-window-seconds:10}") int window = 10;

    void compute(boolean full, Long[] plans, Long[] switches) {
        jdbc.update("""
            with fresh as materialized (
                select *,2*coalesce(poll_seconds*1000,?)*interval '1 millisecond' as lifetime
                from link_port_observations where last_poll_time>now()-2*coalesce(poll_seconds*1000,?)*interval '1 millisecond'
            ), observations as (
                select l.*,case when l.port_b_id is null or is_passive_panel(l.port_b_id) then 'NOT_APPLICABLE' else coalesce(l.communication,'UNKNOWN') end as management,
                    case when l.port_b_id is null or is_passive_panel(l.port_b_id) then 'NOT_APPLICABLE' else coalesce(v.state,'UNKNOWN') end as rfid,v.reason_code,v.panel_jumper_uid as uid,v.panel_observed_at,
                    coalesce(p.oper_status,'UNKNOWN') as business,p.last_poll_time,p.speed_mbps,p.baseline_mbps,
                    p.crc_delta,p.prior_crc,p.prior_speed,p.prior_time,p.prior_oper,
                    test.result_status as vct,test.test_time,
                    test.test_status='COMPLETED' and test.test_time>=now()-p.lifetime and p.id is not null as recent_vct,
                    case when p.id is null or l.expected_mac !~ '^[0-9A-F]{12}$' or l.expected_mac is null then 'UNKNOWN'
                         when exists(select from nms_mac_snapshots s where s.switch_port_id=p.id and s.snapshot_time=p.last_poll_time
                            and regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g')=l.expected_mac) then 'MATCH'
                         when lost.id is not null then 'LOST' else 'UNKNOWN' end as terminal,
                    lost.id as lost_event_id,moves.mac_event_id,moves.event_time,
                    coalesce(moves.candidates,simultaneous.candidates) as candidates,moves.candidate_names,
                    before_change.id as prior_fact_id,
                    p.prior_time>=greatest(l.plan_version,p.last_poll_time-p.lifetime) and p.prior_oper='UP'
                        and p.oper_status='UP' as consecutive,
                    p.changed_at,p.previous_oper_status
                from link_endpoints l
                left join fresh p on p.id=l.switch_port_id and p.last_poll_time>=l.plan_version
                left join planned_link_verifications v on v.planned_link_id=l.planned_link_id and v.panel_online
                    and l.communication='ONLINE' and v.panel_observed_at between
                    greatest(l.plan_version,now()-?*interval '1 millisecond') and now()
                left join lateral (
                    select * from nms_vct_test_records where switch_port_id=l.switch_port_id
                        and test_time between l.plan_version and now() order by test_time desc,id desc limit 1
                ) test on true
                left join lateral (
                    select id from nms_mac_events e where e.switch_port_id=p.id and e.event_type='MAC_LOST'
                        and e.status='OPEN' and e.event_time between l.plan_version and now()
                        and regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')=l.expected_mac
                    order by id desc limit 1
                ) lost on true
                left join lateral (
                    select f.id from nms_patch_panel_event_facts f where f.dtu_id=l.dtu_id and f.panel_id=l.panel_id
                        and f.port_no=l.panel_port and f.fact_type in ('STATUS','EVENT')
                        and f.actual_jumper_uid=v.panel_jumper_uid
                        and f.payload_timestamp between extract(epoch from greatest(l.plan_version,p.changed_at-?*interval '1 millisecond')::timestamptz)*1000
                          and extract(epoch from p.changed_at::timestamptz)*1000
                        and not exists(select from nms_patch_panel_event_facts diff where diff.dtu_id=f.dtu_id
                            and diff.panel_id=f.panel_id and diff.port_no=f.port_no and diff.payload_timestamp>f.payload_timestamp
                            and (diff.event_type='DISCONNECT' or diff.actual_jumper_uid is distinct from f.actual_jumper_uid))
                    order by f.payload_timestamp desc limit 1
                ) before_change on p.oper_status='DOWN' and p.previous_oper_status='UP'
                    and v.state='CORRECT' and v.panel_observed_at>p.changed_at
                left join lateral (
                    select array_agg(distinct dest.id order by dest.id) as candidates,min(e.id) as mac_event_id,
                        min(e.event_time) as event_time,
                        array_agg(distinct concat(dest.switch_name,' / ',dest.if_name,' (#',dest.id,')')) as candidate_names
                    from nms_mac_events e join fresh dest on dest.id=e.switch_port_id
                    join nms_mac_snapshots s on s.switch_port_id=dest.id and s.snapshot_time=dest.last_poll_time
                    where e.previous_switch_port_id=p.id and e.event_type='MAC_MOVED' and e.status='OPEN'
                        and e.detail_json->>'planned_link_id'=l.planned_link_id::text
                        and e.event_time between p.changed_at and now() and p.changed_at>=l.plan_version and p.changed_at<=p.last_poll_time
                        and dest.customer_id is not distinct from p.customer_id and dest.terminal and dest.mac_count=1
                        and dest.oper_status='UP' and dest.previous_oper_status='DOWN'
                        and dest.changed_at between p.changed_at-p.lifetime and p.changed_at+p.lifetime
                        and dest.changed_at>=l.plan_version and dest.changed_at<=dest.last_poll_time and dest.id<>p.id
                        and regexp_replace(upper(trim(e.mac_address)), '[:.-]', '', 'g')=l.expected_mac
                        and regexp_replace(upper(trim(s.mac_address)), '[:.-]', '', 'g')=l.expected_mac
                ) moves on before_change.id is not null and p.terminal and p.mac_count=0
                left join lateral (
                    select array_agg(dest.id order by dest.id) as candidates from fresh dest
                    where dest.switch_id=p.switch_id and dest.id<>p.id and dest.terminal
                        and dest.oper_status='UP' and dest.previous_oper_status='DOWN'
                        and dest.changed_at>=l.plan_version and dest.changed_at<=dest.last_poll_time
                        and abs(extract(epoch from dest.changed_at-p.changed_at))<=?
                    having count(*)>1
                ) simultaneous on moves.mac_event_id is null and before_change.id is not null and p.terminal
                where ? or l.planned_link_id=any(?::bigint[]) or l.switch_id=any(?::bigint[])
            ), classified as (
                select o.*,case
                    when cardinality(candidates)>1 then 'AMBIGUOUS'
                    when cardinality(candidates)=1 then 'SUSPECTED_SWITCH_PORT_MOVE'
                    when reason_code='PANEL_DISCONNECTED' and business='DOWN' then 'DISCONNECTED_DOWN'
                    when reason_code='PANEL_DISCONNECTED' and consecutive and exists(
                        select from link_event_correlations f where f.planned_link_id=o.planned_link_id
                          and f.plan_version=o.plan_version and f.diagnosis in ('DISCONNECT','ILLEGAL_DISCONNECT')
                          and f.observed_at<=o.prior_time and not exists(select from link_event_correlations newer
                            where newer.planned_link_id=f.planned_link_id and newer.observed_at>f.observed_at
                              and newer.diagnosis in ('CONNECT','MOVE','ILLEGAL_CONNECT'))) then 'DISCONNECTED_UP'
                    when reason_code='PANEL_UID_MISMATCH' and business='UP' then 'UID_MISMATCH_UP'
                    when business='DOWN' and prior_fact_id is not null then 'TERMINAL_OR_CABLE'
                    when management in ('OFFLINE','UNREACHABLE') and business='UP' then 'MANAGEMENT_ONLY'
                    when rfid='CORRECT' and business='UP' then 'CONNECTED_UP'
                    else 'UNCONFIRMED' end as diagnosis,
                    case when recent_vct and vct='FAULT' then 'VCT_FAULT'
                        when consecutive and ((speed_mbps>0 and prior_speed>0 and greatest(speed_mbps,prior_speed)<baseline_mbps)
                        or (crc_delta>0 and prior_crc>0)) then 'DEGRADED'
                        when consecutive and crc_delta=0 and prior_crc=0 and speed_mbps>0 and prior_speed>0
                            and (baseline_mbps is null or least(speed_mbps,prior_speed)>=baseline_mbps) then 'NORMAL' else 'UNKNOWN' end as quality
                from observations o
            )
            insert into link_health_states(planned_link_id,plan_version,status,evidence)
            select planned_link_id,plan_version,case
                when rfid='ERROR' or business='DOWN' or quality='VCT_FAULT' then 'FAULT'
                when management in ('OFFLINE','UNREACHABLE') or quality='DEGRADED' or terminal='LOST' then 'WARNING'
                when (rfid='NOT_APPLICABLE' or (rfid='CORRECT' and management='ONLINE')) and business='UP' and terminal='MATCH'
                    and quality='NORMAL' then 'NORMAL' else 'UNKNOWN' end,to_jsonb(c) from classified c
            on conflict(planned_link_id) do update set evidence=excluded.evidence,status=excluded.status,
                plan_version=excluded.plan_version,computed_at=now()
            where link_health_states.evidence is distinct from excluded.evidence
               or link_health_states.computed_at<=now()-interval '25 seconds'
            """,period,period,panelAge.toMillis(),panelAge.toMillis(),Math.max(1,window),full,plans,switches);
        jdbc.update("""
            insert into link_event_correlations(planned_link_id,plan_version,location,switch_port_id,patch_port_id,
                event_key,observed_at,diagnosis,fact_id,mac_event_id,uid,mac,candidates)
            select planned_link_id,plan_version,e->>'location',(e->>'switch_port_id')::bigint,(e->>'port_b_id')::bigint,
                'M:'||(e->>'mac_event_id'),(e->>'event_time')::timestamp,e->>'diagnosis',(e->>'prior_fact_id')::bigint,
                (e->>'mac_event_id')::bigint,e->>'uid',e->>'expected_mac',
                array(select jsonb_array_elements_text(e->'candidates')::bigint)
            from link_health_states h cross join lateral (select h.evidence as e) data
            where h.computed_at=now() and e->>'mac_event_id' is not null
            on conflict(planned_link_id,plan_version,event_key) do update set
                candidates=excluded.candidates,diagnosis=excluded.diagnosis
            where link_event_correlations.candidates is distinct from excluded.candidates
            """);
    }
}
