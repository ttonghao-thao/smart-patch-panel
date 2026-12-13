-- Legacy RS485 projection hard-coded bus_no=1. Only explicit confirmations establish a bus.
create table dtu_management_ports (
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    port_no integer not null check (port_no between 1 and 128),
    primary key (dtu_id, port_no)
);
alter table dtu_panels
    add column management_port integer,
    add column confirmed_position integer check (confirmed_position between 1 and 128),
    add column topology_updated_at timestamp,
    add column status_sample_ms bigint,
    add column status_received_at timestamp,
    add column offline_since timestamp,
    add column last_success_at timestamp,
    add constraint fk_panel_bus foreign key (dtu_id,management_port) references dtu_management_ports(dtu_id,port_no);
create unique index uq_panel_bus_position on dtu_panels(dtu_id,management_port,confirmed_position) where active;
update dtu_panels set last_success_at=last_poll_time where last_poll_time between timestamp '2000-01-01' and now();
create table panel_state_changes (
    id bigserial primary key, panel_row_id bigint references dtu_panels(id) on delete cascade,
    kind varchar(16) not null, observed_at timestamp not null default now(), details text
);
create index ix_panel_changes on panel_state_changes(panel_row_id, observed_at);
create function track_panel_state() returns trigger language plpgsql as $$
begin
    if (old.active,old.panel_id,old.management_port,old.confirmed_position)
        is distinct from (new.active,new.panel_id,new.management_port,new.confirmed_position) then
        new.topology_updated_at := now();
        insert into panel_state_changes(panel_row_id,kind,details) values(new.id,'TOPOLOGY',
          concat_ws(' ',old.panel_id,old.management_port,old.confirmed_position,'→',new.panel_id,new.management_port,new.confirmed_position));
    end if;
    if old.status_sample_ms is not null and new.status_sample_ms > old.status_sample_ms and
       (old.offline_since is null) <> (new.offline_since is null) then
        insert into panel_state_changes(panel_row_id,kind) values(new.id,'COMMUNICATION');
    end if;
    return new;
end $$;
create trigger panel_change before update on dtu_panels for each row execute function track_panel_state();

create view panel_runtime as
select p.*,case
  when not p.active or d.archived then 'UNKNOWN'
  when d.online_status='OFFLINE' then 'UNREACHABLE'
  when d.online_status<>'ONLINE' or p.status_received_at is null or p.status_received_at < now()-interval '5 minutes'
    or p.status_sample_ms not between extract(epoch from now()-interval '5 minutes')*1000 and extract(epoch from now()+interval '30 seconds')*1000 then 'UNKNOWN'
  when p.offline_since is not null then 'OFFLINE'
  when p.last_success_at >= now()-interval '5 minutes' and p.last_success_at <= now()+interval '30 seconds' then 'ONLINE'
  else 'UNKNOWN' end as communication
from dtu_panels p join dtu_controllers d on p.dtu_id=d.id;
