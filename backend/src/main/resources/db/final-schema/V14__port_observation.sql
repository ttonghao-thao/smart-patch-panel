create index ix_trap_expiry on switch_traps(last_seen_at);
create index ix_panel_expiry on panel_state_changes(observed_at);
create index ix_mac_expiry on nms_mac_snapshots(snapshot_time);
create index ix_mac_evidence on nms_mac_snapshots(switch_port_id,snapshot_time);
alter table nms_mac_policies add column baseline_mbps integer check (baseline_mbps>0),
    add column important boolean not null default false;
create table switch_port_samples (
    id bigserial primary key,
    switch_port_id bigint not null references nms_switch_ports(id) on delete cascade,
    device_port_id bigint references ports(id) on delete set null,
    sampled_at timestamp not null default now(),
    admin_status varchar(32), oper_status varchar(32), speed_mbps bigint,
    utilization double precision, errors_per_sec double precision,
    unique(switch_port_id,sampled_at)
);
create index ix_port_history on switch_port_samples(sampled_at);
create view switch_port_location as
select sp.id as switch_port_id, sp.switch_id,sp.device_port_id,sp.if_name,sw.switch_name,
       link.id as link_id,link.updated_at as link_updated_at,link.port_b_id as patch_port_id,ip.id as info_point_id,
       concat_ws(' / ',b.name,f.name,room.name,r.name,pp.device_id,p.port_name,ip.code) as location
from nms_switch_ports sp join nms_switches sw on sw.id=sp.switch_id
left join planned_port_links link on link.port_a_id=sp.device_port_id and link.status='ACTIVE'
left join ports p on p.id=link.port_b_id left join devices pp on pp.id=p.device_id
left join info_points ip on ip.id=link.info_point_id
left join racks r on r.id=coalesce(link.rack_id,sw.rack_id)
left join rooms room on room.id=coalesce(ip.room_id,r.room_id)
left join floors f on f.id=room.floor_id left join buildings b on b.id=f.building_id;

-- Reject resets and ambiguous deltas. Only a near-boundary decrease is treated as a wrap.
create function switch_delta(old_sample jsonb,new_sample jsonb,k text,idx text) returns numeric
language sql immutable as $$
with counters as (
    select (old_sample->k->>idx)::numeric as before_val,(new_sample->k->>idx)::numeric as after_val,
           case when k in ('hcIn','hcOut') then 18446744073709551616::numeric else 4294967296::numeric end as modulus
)
select case when (new_sample->>'ticks')::bigint>(old_sample->>'ticks')::bigint then
    case when after_val>=before_val then after_val-before_val
         when before_val>modulus*0.9 and after_val<modulus*0.1 then modulus-before_val+after_val end
end from counters $$;
