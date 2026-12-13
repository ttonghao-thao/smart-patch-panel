-- Convert local wall time using the session time zone before comparing it with UTC Unix milliseconds.
create or replace view panel_runtime as
select p.*,case
  when not p.active or d.archived then 'UNKNOWN'
  when d.online_status='OFFLINE' then 'UNREACHABLE'
  when d.online_status is distinct from 'ONLINE' or p.status_received_at is null or p.status_sample_ms is null
    or p.status_received_at < now()-interval '5 minutes'
    or p.status_sample_ms not between extract(epoch from now()-interval '5 minutes')*1000 and extract(epoch from now()+interval '30 seconds')*1000
    or d.last_outage_at>=p.status_received_at or extract(epoch from d.last_outage_at::timestamptz)*1000 >= p.status_sample_ms then 'UNKNOWN'
  when p.offline_since is not null then 'OFFLINE'
  when (d.last_outage_at is null or p.last_success_at>d.last_outage_at) and p.last_success_at >= now()-interval '5 minutes' and p.last_success_at <= now()+interval '30 seconds' then 'ONLINE'
  else 'UNKNOWN' end as communication
from dtu_panels p join dtu_controllers d on p.dtu_id=d.id;
