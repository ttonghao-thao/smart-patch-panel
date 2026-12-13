-- Old MQTT projection used a constant bus and substituted position 1 for missing data.
-- Unknown observations must coexist without overwriting another panel's confirmed position.
alter table nms_dtu_rs485_nodes alter column chain_position drop not null,
    alter column chain_position drop default;
create index ix_switch_history_port on switch_port_samples(device_port_id,sampled_at desc);
create index ix_pending_traps on switch_traps(switch_id,last_seen_at) where state='PENDING';
alter table dtu_controllers add column last_outage_at timestamp;
create function remember_dtu_outage() returns trigger language plpgsql as $$
begin
  if new.online_status='OFFLINE' and old.online_status is distinct from 'OFFLINE' then
    new.last_outage_at := now();
  end if;
  return new;
end $$;
create trigger remember_outage before update of online_status on dtu_controllers
    for each row execute function remember_dtu_outage();
update dtu_controllers set last_outage_at=coalesce(offline_at,now()) where online_status='OFFLINE';
create or replace view panel_runtime as
select p.*,case
  when not p.active or d.archived then 'UNKNOWN'
  when d.online_status='OFFLINE' then 'UNREACHABLE'
  when d.online_status is distinct from 'ONLINE' or p.status_received_at is null or p.status_sample_ms is null
    or p.status_received_at < now()-interval '5 minutes'
    or p.status_sample_ms not between extract(epoch from now()-interval '5 minutes')*1000 and extract(epoch from now()+interval '30 seconds')*1000
    or d.last_outage_at>=p.status_received_at or extract(epoch from d.last_outage_at)*1000 >= p.status_sample_ms then 'UNKNOWN'
  when p.offline_since is not null then 'OFFLINE'
  when (d.last_outage_at is null or p.last_success_at>d.last_outage_at) and p.last_success_at >= now()-interval '5 minutes' and p.last_success_at <= now()+interval '30 seconds' then 'ONLINE'
  else 'UNKNOWN' end as communication
from dtu_panels p join dtu_controllers d on p.dtu_id=d.id;
