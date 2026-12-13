alter table switch_traps add column port_check varchar(16), add column checked_at timestamp;
create index ix_link_checked on switch_traps(checked_at) where checked_at is not null;
create index ix_link_trap on switch_traps(switch_id,if_index,received_at desc);
create index ix_link_fact on nms_patch_panel_event_facts(dtu_id,panel_id,port_no,payload_timestamp desc);
create index ix_link_fact_arrival on nms_patch_panel_event_facts(received_at) where fact_type in ('EVENT','ALARM');
create index ix_link_move on nms_mac_events(previous_switch_port_id,event_time desc) where event_type='MAC_MOVED';
alter table switch_port_samples add column crc_delta numeric;
alter table alerts add column parent_alert_id bigint references alerts(id) on delete set null;
create index ix_alert_parent on alerts(parent_alert_id) where parent_alert_id is not null;

-- Historical identifiers survive source retention and plan deletion.
create table link_event_correlations (
    id bigserial primary key,
    planned_link_id bigint not null, plan_version timestamp not null,
    location text not null, switch_port_id bigint, patch_port_id bigint not null,
    event_key text not null, observed_at timestamp not null,
    diagnosis text not null, fact_id bigint, trap_id bigint, mac_event_id bigint,
    uid text, mac text, candidates bigint[] not null default '{}',
    port_check text, checked_at timestamp,
    unique(planned_link_id,plan_version,event_key)
);
create index ix_link_timeline on link_event_correlations(planned_link_id,observed_at desc);
create index ix_link_trap_ref on link_event_correlations(trap_id);
create index ix_link_fact_ref on link_event_correlations(fact_id);
create index ix_link_mac_ref on link_event_correlations(mac_event_id);
create table link_health_states (
    planned_link_id bigint primary key references planned_port_links(id) on delete cascade,
    plan_version timestamp not null, computed_at timestamp not null default now(),
    status text not null check(status in ('NORMAL','WARNING','FAULT','UNKNOWN')),
    evidence jsonb not null
);

create view link_endpoints as
select l.id as planned_link_id,l.updated_at as plan_version,l.rack_id,l.info_point_id,
    l.port_a_id,l.port_b_id,pp.port_id as panel_port,pr.dtu_id,pr.panel_id,pr.communication,
    pr.management_port,mp.id as panel_source_id,sp.id as switch_port_id,sp.switch_id,sp.if_index,
    concat_ws(' / ',b.name,f.name,room.name,r.name,sd.device_id,a.port_name,pd.device_id,pp.port_name,ip.code) as location,
    regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') as expected_mac
from planned_port_links l join ports a on a.id=l.port_a_id join devices sd on sd.id=a.device_id
join ports pp on pp.id=l.port_b_id join devices pd on pd.id=pp.device_id
join racks r on r.id=l.rack_id left join info_points ip on ip.id=l.info_point_id
left join rooms room on room.id=coalesce(ip.room_id,r.room_id)
left join floors f on f.id=room.floor_id left join buildings b on b.id=f.building_id
left join info_point_profiles profile on profile.info_point_id=ip.id
left join lateral (select p.* from panel_runtime p where p.device_id=pd.id and p.active
    and not exists(select from dtu_panels other where other.active and other.device_id=pd.id and other.id<>p.id)) pr on true
left join nms_patch_panel_ports mp on mp.dtu_id=pr.dtu_id and mp.panel_id=pr.panel_id and mp.port_no=pp.port_id
left join nms_switches sw on sw.device_id=sd.id and sd.status='ACTIVE'
left join nms_switch_ports sp on sp.switch_id=sw.id and sp.device_port_id=a.id and sp.status<>'STALE'
where l.status='ACTIVE';

-- Only complete samples are eligible. Roles must be explicitly assigned and unambiguous.
create view link_port_observations as
select sp.id,sp.device_port_id,sp.switch_id,sp.oper_status,sp.admin_status,sp.mac_count,
    sp.last_poll_time,sw.customer_id,sp.if_name,sw.switch_name,policy.baseline_mbps,
    policy.terminal and sp.physical_interface and sp.if_type is distinct from 161 and sp.admin_status='UP' and sp.mac_count<=1
        and (m.metrics->'bridges'->>sp.if_index::text) is null as terminal,
    sw.poll_seconds,change.changed_at,change.previous_oper_status,
    sample.speed_mbps,sample.crc_delta,prior.speed_mbps as prior_speed,prior.crc_delta as prior_crc,
    prior.sampled_at as prior_time,prior.oper_status as prior_oper
from nms_switch_ports sp join nms_switches sw on sw.id=sp.switch_id
join devices d on d.id=sw.device_id and d.status='ACTIVE'
join ports p on p.id=sp.device_port_id and p.device_id=d.id
left join switch_port_state_changes change on change.device_port_id=p.id
left join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sp.last_poll_time
left join lateral (
    select count(*)=1 and bool_and(port_role in ('NORMAL_TERMINAL','PRINTER','CAMERA','ACCESS_CONTROL')
        and mac_limit=1 and mac_policy='STRICT_SINGLE') as terminal,max(baseline_mbps) as baseline_mbps
    from nms_mac_policies where device_port_id=p.id and status='ACTIVE'
) policy on true
left join switch_port_samples sample on sample.switch_port_id=sp.id and sample.sampled_at=sp.last_poll_time
left join lateral (
    select * from switch_port_samples s where s.switch_port_id=sp.id and s.device_port_id=p.id
    and s.sampled_at<sp.last_poll_time order by s.sampled_at desc limit 1
) prior on true
where sw.online_status='ONLINE' and sw.collection_status='COMPLETE' and sp.status<>'STALE'
    and sp.last_poll_time=sw.last_successful_poll_at and sw.last_poll_time=sw.last_successful_poll_at
    and sp.last_poll_time<=now();

create view link_alarm_relations as
with active as (
    select * from alerts where lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
), relationships as (
    select parent.id as parent_id,child.id as child_id
    from active parent join active child on child.source_id=parent.source_id and child.source_type='DTU'
    where parent.alert_type='DTU_OFFLINE' and parent.source_type='DTU'
        and child.alert_type in ('DTU_PORT_OFFLINE','PANEL_OFFLINE','PANEL_MULTIPLE','CASCADE_INTERRUPTED','PANEL_FLAPPING')
    union all
    select parent.id,child.id from active parent join link_health_states h on h.planned_link_id=parent.source_id
        and parent.merge_key=parent.alert_type||':'||h.planned_link_id||':'||h.plan_version
    join link_endpoints l on l.planned_link_id=h.planned_link_id and l.plan_version=h.plan_version
    join active child on child.first_seen_at>=l.plan_version and (
        (parent.alert_type='LINK_QUALITY' and child.source_type='SWITCH_PORT'
            and child.source_id=l.switch_port_id and child.alert_type in ('PORT_SPEED','PORT_QUALITY'))
        or (parent.alert_type='DISCONNECTED_DOWN' and (
            (child.source_type='SWITCH_PORT' and child.source_id=l.switch_port_id and child.alert_type='IMPORTANT_DOWN')
            or (child.source_type='MAC_EVENT' and child.source_id=(h.evidence->>'lost_event_id')::bigint)
            or (child.source_type='PATCH_PANEL_PORT' and child.source_id=l.panel_source_id
                and child.alert_type='ILLEGAL_DISCONNECT')))
        or (parent.alert_type='SUSPECTED_SWITCH_PORT_MOVE' and child.source_type='MAC_EVENT'
            and child.source_id::text=parent.last_payload->>'mac_event_id'))
    where parent.source_type='PLANNED_LINK'
)
select child_id,max(parent_id) as parent_id from relationships group by child_id;
