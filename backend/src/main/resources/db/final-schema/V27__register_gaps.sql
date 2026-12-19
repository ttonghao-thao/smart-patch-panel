-- NULL means no REGISTER snapshot since upgrade. An empty array is an explicit observation.
alter table dtu_controllers
    add column register_addresses integer[],
    add column register_sample_ms bigint,
    add column register_expected integer,
    add column register_reported integer;

-- Monitor only. Inferred gaps must never become assets or authorize offline deletion.
create view dtu_monitor_panels as
with observations as not materialized (
    select d.id as dtu_id, d.last_register_at, d.register_sample_ms,
           d.register_addresses, d.register_expected, d.register_reported,
           (d.online_status='ONLINE' and d.register_addresses is not null and d.panel_count=d.register_expected
            and (d.last_outage_at is null or d.last_register_at>d.last_outage_at)) as current_register
    from dtu_controllers d where not d.archived
), slots as (
    select p.dtu_id,p.id,p.address,p.management_port,p.status_sample_ms,p.communication
    from panel_runtime p where p.active
    union all
    select d.dtu_id,null,g.address,null,null,'UNKNOWN'
    from observations d cross join lateral generate_series(1,d.register_expected) g(address)
    where d.current_register and not (g.address=any(d.register_addresses))
      and not exists (select 1 from dtu_panels p where p.dtu_id=d.dtu_id and p.active and p.address=g.address)
), evidence as (
    select s.*,d.register_expected,d.register_reported,
           d.current_register and d.register_reported>d.register_expected as register_excess,
           d.current_register and coalesce(s.status_sample_ms,-1)<=d.register_sample_ms
             and s.address between 1 and d.register_expected
             and not (s.address=any(d.register_addresses)) as register_missing,
           d.current_register and coalesce(s.status_sample_ms,-1)<=d.register_sample_ms
             and d.last_register_at>=now()-interval '5 minutes'
             and s.address=any(d.register_addresses) as register_online
    from slots s join observations d on d.dtu_id=s.dtu_id
)
select dtu_id,id,address,management_port,register_expected,register_reported,register_missing,register_online,register_excess,
       case when register_missing then 'OFFLINE' when register_online then 'ONLINE'
            else communication end as communication
from evidence;
