alter table dtu_controllers
    add column panel_summary_ms bigint,
    add column panel_deficit_ms bigint,
    add column removed_panel_addresses integer[] not null default '{}';

-- V27 still owns registration slots and outage handling. Only a complete, fresh
-- controller census can identify a silent address without a panel OFFLINE packet.
alter view dtu_monitor_panels rename to registered_monitor_panels;
create view dtu_monitor_panels as
with observations as not materialized (
    select m.*,d.panel_count,d.panel_online,d.panel_offline,d.panel_deficit_ms,
           cardinality(d.removed_panel_addresses) as removed_count,
           d.online_status='ONLINE' and d.panel_deficit_ms is not null
             and d.panel_summary_ms between extract(epoch from now()-interval '180 seconds')*1000
                                       and extract(epoch from now()+interval '30 seconds')*1000
             and d.panel_online+d.panel_offline=d.panel_count and d.panel_offline>0
             and (cardinality(d.removed_panel_addresses)=0 or d.removed_panel_addresses <@ d.register_addresses)
             and (d.last_outage_at is null or d.panel_deficit_ms>extract(epoch from d.last_outage_at::timestamptz)*1000)
             as valid_summary,
           m.communication='ONLINE' and p.status_sample_ms>=d.panel_deficit_ms
             and p.last_success_at>=to_timestamp(d.panel_deficit_ms/1000.0) as confirmed_online,
           (p.status_sample_ms is null or p.status_sample_ms<d.panel_deficit_ms
             or p.status_sample_ms<extract(epoch from now()-interval '5 minutes')*1000) as silent,
           greatest(p.last_success_at,case when p.address=any(d.register_addresses)
               then to_timestamp(d.register_sample_ms/1000.0)::timestamp end) as last_online_at
    from registered_monitor_panels m
    join dtu_controllers d on d.id=m.dtu_id
    left join dtu_panels p on p.id=m.id
    where m.id is not null or not (m.address=any(d.removed_panel_addresses))
), census as (
    select dtu_id from observations
    group by dtu_id,panel_count,panel_online,panel_offline,removed_count
    having bool_and(valid_summary is true and id is not null and address between 1 and panel_count
                    and register_missing is not true)
       and count(*)+removed_count=panel_count and count(distinct address)=count(*)
       and count(*) filter(where confirmed_online)=panel_online
       and count(*) filter(where communication='OFFLINE' or silent)+removed_count=panel_offline
), states as (
    select o.*, c.dtu_id is not null and silent and communication<>'OFFLINE' as runtime_missing,
           c.dtu_id is null and panel_deficit_ms is not null and panel_online+panel_offline=panel_count
             and silent and communication='ONLINE' as awaiting_status
    from observations o left join census c using(dtu_id)
)
select dtu_id,id,address,management_port,register_expected,register_reported,register_missing,
       register_online and not runtime_missing and not awaiting_status as register_online,register_excess,
       case when runtime_missing then 'OFFLINE' when awaiting_status then 'UNKNOWN'
            else communication end as communication,
       runtime_missing,awaiting_status,last_online_at,
       case when runtime_missing then to_timestamp(panel_deficit_ms/1000.0)::timestamp end as inferred_since
from states;

-- Keep V18's ownership and ambiguity checks. Registration gaps by themselves
-- never authorize asset deletion. A newer REGISTER overrides stale offline data.
alter view panel_asset_ownership rename to panel_ownership_candidates;
create view panel_asset_ownership as
select a.id,a.device_id,a.dtu_id,a.panel_id,a.address,a.confirmed_position,a.active,a.last_seen_at,
       case when m.register_missing then 'UNKNOWN' else coalesce(m.communication,a.communication) end as communication
from panel_ownership_candidates a left join dtu_monitor_panels m on m.id=a.id;
