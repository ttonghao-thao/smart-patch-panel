alter table racks add column if not exists width_mm integer not null default 600;
alter table racks add column if not exists depth_mm integer not null default 1000;
alter table racks add column if not exists height_mm integer not null default 2000;

alter table devices add column if not exists depth_mm integer;

alter table device_model_ports add column if not exists col_no integer;
alter table device_model_ports add column if not exists width_percent numeric(8,4) not null default 2.4000;
alter table device_model_ports add column if not exists height_percent numeric(8,4) not null default 18.0000;

create table planned_port_links (
    id bigserial primary key,
    rack_id bigint not null references racks(id) on delete cascade,
    port_a_id bigint not null references ports(id) on delete cascade,
    port_b_id bigint not null references ports(id) on delete cascade,
    link_label varchar(128),
    status varchar(32) not null default 'ACTIVE',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_planned_port_link_distinct_ports check (port_a_id <> port_b_id)
);
create index idx_planned_port_links_rack on planned_port_links(rack_id);
create index idx_planned_port_links_port_a on planned_port_links(port_a_id);
create index idx_planned_port_links_port_b on planned_port_links(port_b_id);

create table actual_port_links (
    id bigserial primary key,
    rack_id bigint not null references racks(id) on delete cascade,
    port_a_id bigint not null references ports(id) on delete cascade,
    port_b_id bigint not null references ports(id) on delete cascade,
    detected_by varchar(32) not null default 'MOCK',
    confidence numeric(5,4) not null default 1.0000,
    adapter_online boolean not null default true,
    status varchar(32) not null default 'CONNECTED',
    detected_at timestamp not null default now(),
    disconnected_at timestamp,
    metadata text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_actual_port_link_distinct_ports check (port_a_id <> port_b_id),
    constraint chk_actual_port_link_confidence check (confidence >= 0 and confidence <= 1)
);
create index idx_actual_port_links_rack on actual_port_links(rack_id);
create index idx_actual_port_links_port_a on actual_port_links(port_a_id);
create index idx_actual_port_links_port_b on actual_port_links(port_b_id);

create or replace function enforce_active_planned_port_endpoint()
returns trigger
language plpgsql
as $$
begin
    if new.status = 'ACTIVE' and exists (
        select 1
        from planned_port_links existing
        where existing.status = 'ACTIVE'
          and existing.id <> coalesce(new.id, -1)
          and (
            existing.port_a_id in (new.port_a_id, new.port_b_id)
            or existing.port_b_id in (new.port_a_id, new.port_b_id)
          )
    ) then
        raise exception 'planned link endpoint is already occupied' using errcode = '23505';
    end if;
    return new;
end;
$$;

create trigger trg_planned_port_endpoint_unique
before insert or update of port_a_id, port_b_id, status on planned_port_links
for each row execute function enforce_active_planned_port_endpoint();

create or replace function enforce_active_actual_port_endpoint()
returns trigger
language plpgsql
as $$
begin
    if new.status = 'CONNECTED' and exists (
        select 1
        from actual_port_links existing
        where existing.status = 'CONNECTED'
          and existing.id <> coalesce(new.id, -1)
          and (
            existing.port_a_id in (new.port_a_id, new.port_b_id)
            or existing.port_b_id in (new.port_a_id, new.port_b_id)
          )
    ) then
        raise exception 'actual link endpoint is already occupied' using errcode = '23505';
    end if;
    return new;
end;
$$;

create trigger trg_actual_port_endpoint_unique
before insert or update of port_a_id, port_b_id, status on actual_port_links
for each row execute function enforce_active_actual_port_endpoint();

insert into ports(device_id, name, port_type, status)
select device.id, template.port_name, template.port_type, 'FREE'
from devices device
join device_model_ports template on template.model_id = device.model_id
where not exists (
    select 1
    from ports existing
    where existing.device_id = device.id
      and existing.name = template.port_name
);
