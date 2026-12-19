-- Keep the REGISTER pairs even when a confirmed offline asset is later deleted.
alter table dtu_controllers add column register_positions integer[];
update dtu_controllers d set register_positions=array(
    select p.position from unnest(d.register_addresses) with ordinality a(address,ord)
    left join dtu_panels p on p.dtu_id=d.id and p.active and p.address=a.address
    order by a.ord
) where d.register_addresses is not null;

create or replace view registered_monitor_panels as
with observations as (
    select d.id as dtu_id,d.last_register_at,d.register_sample_ms,d.register_addresses,
           d.register_expected,d.register_reported,d.removed_panel_addresses,
           array(select position from unnest(d.register_addresses,d.register_positions) a(address,position)
                 where address=any(d.removed_panel_addresses) and position is not null) as removed_positions,
           (d.online_status='ONLINE' and d.register_addresses is not null and d.panel_count=d.register_expected
            and (d.last_outage_at is null or d.last_register_at>d.last_outage_at)) is true as current_register
    from dtu_controllers d where not d.archived
), members as (
    select p.dtu_id,p.id,p.address,p.position,p.communication,
           (p.address=any(d.register_addresses) or p.status_sample_ms>d.register_sample_ms) is true as observed,
           d.current_register and coalesce(p.status_sample_ms,-1)<=d.register_sample_ms
             and d.last_register_at>=now()-interval '5 minutes'
             and p.address=any(d.register_addresses) as register_online
    from panel_runtime p join observations d on d.dtu_id=p.dtu_id where p.active
), reliable as (
    -- Never project missing devices from ambiguous or incomplete position mappings.
    select d.dtu_id,d.register_expected,d.removed_positions
    from observations d left join members p on p.dtu_id=d.dtu_id and p.observed
    where d.current_register and d.register_expected>0
      and cardinality(d.removed_positions)=cardinality(d.removed_panel_addresses)
    group by d.dtu_id,d.register_expected,d.removed_positions
    having count(p.id)=count(distinct p.position)
       and count(p.id)=count(*) filter(where p.position between 1 and d.register_expected
                                       and not (p.position=any(d.removed_positions)))
), gaps as (
    select d.dtu_id,g.position,case when count(p.id)=1 then min(p.id) end as historical_id
    from reliable d cross join lateral generate_series(1,d.register_expected) g(position)
    left join members p on p.dtu_id=d.dtu_id and p.position=g.position
    where not (g.position=any(d.removed_positions))
    group by d.dtu_id,g.position having count(*) filter(where p.observed)=0
), slots as (
    select p.dtu_id,p.id,p.address,p.position,p.communication,p.register_online,false as register_missing
    from members p join observations d on d.dtu_id=p.dtu_id
    where not d.current_register or d.register_expected=0 or p.observed
    union all
    select g.dtu_id,p.id,p.address,g.position,'OFFLINE',false,true
    from gaps g left join members p on p.id=g.historical_id
)
select s.dtu_id,s.id,s.address,1 as management_port,d.register_expected,d.register_reported,
       s.register_missing,s.register_online,d.current_register and d.register_reported>d.register_expected as register_excess,
       case when s.register_online then 'ONLINE' else s.communication end as communication,
       s.position,d.removed_positions
from slots s join observations d on d.dtu_id=s.dtu_id;

-- panel_count is a quantity. A complete sparse chain can identify silent
-- members from the same fresh census as a sequential chain.
create or replace view dtu_monitor_panels as
with observations as not materialized (
    select m.*,d.panel_count,d.panel_online,d.panel_offline,d.panel_deficit_ms,
           -- A historical asset omitted from the latest REGISTER cannot fill a slot
           -- unless a newer individual observation confirms its membership.
           (d.register_addresses is null or m.address=any(d.register_addresses)
             or p.status_sample_ms>d.register_sample_ms) as observed_member,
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
), census as (
    select dtu_id from observations
    group by dtu_id,panel_count,panel_online,panel_offline,removed_count
    having bool_and(valid_summary is true and id is not null and address is not null
                    and observed_member is true and register_missing is not true)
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
       case when runtime_missing then to_timestamp(panel_deficit_ms/1000.0)::timestamp end as inferred_since,
       position,removed_positions
from states;
