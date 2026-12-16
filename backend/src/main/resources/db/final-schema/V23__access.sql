create table access_devices (
    id bigserial primary key,
    code text not null unique check (btrim(code)<>''),
    name text not null check (btrim(name)<>''),
    asset_id bigint unique references devices on delete set null,
    type_code text references device_types(code),
    mode text not null check(mode in ('UNKNOWN','TERMINAL','PHONE','BRIDGE','TUNNEL','NAT','SWITCH','AC','AP')),
    brand text, model text, ip text,
    macs text[] not null default '{}',
    point_id bigint references info_points on delete set null,
    parent_id bigint references access_devices,
    manager_id bigint references access_devices,
    interface_name text,
    archived boolean not null default false,
    version bigint not null default 1,
    changed_by text not null,
    reason text not null,
    check(num_nonnulls(point_id,parent_id)<=1),
    check(id<>parent_id and id<>manager_id)
);
create unique index access_point_root on access_devices(point_id) where not archived;
create index access_parent on access_devices(parent_id);
create table access_events (
    id bigserial primary key, at_time timestamptz not null default now(),
    kind text not null, source_id bigint, identity text, previous_value text, current_value text,
    context jsonb not null default '{}', actor text not null
);
create index access_event_time on access_events(at_time desc,id desc);
create index access_event_identity on access_events(identity,at_time desc);
create view access_tree as
with recursive tree as (
    select d.id,d.point_id,array[d.id] as path,array[d.name] as names
    from access_devices d where d.parent_id is null and not d.archived
    union all
    select d.id,t.point_id,t.path||d.id,t.names||d.name
    from tree t join access_devices d on d.parent_id=t.id
    where not d.archived and not d.id=any(t.path)
)
select t.*,i.code point_code,l.id link_id,l.updated_at plan_version,l.port_a_id,l.port_b_id,
       s.device_id switch_code,p.port_name
from tree t left join info_points i on i.id=t.point_id
left join planned_port_links l on l.info_point_id=t.point_id and l.status='ACTIVE'
left join ports p on p.id=l.port_a_id left join devices s on s.id=p.device_id;

create function access_change() returns trigger language plpgsql as $$
begin
    if tg_op='UPDATE' then
        new.version:=old.version+1;
        if old.asset_id is not null and new.asset_id is null and new.changed_by=old.changed_by
            and not exists(select from devices where id=old.asset_id) then
            new.parent_id:=null;
            new.point_id:=null;
            new.manager_id:=null;
            new.changed_by:='SYSTEM';
            new.reason:='资产删除';
        end if;
        if old.point_id is not null and new.point_id is null
            and not exists(select from info_points where id=old.point_id) then
            new.changed_by:='SYSTEM';
            new.reason:='信息点删除';
        end if;
    end if;
    insert into access_events(kind,source_id,identity,previous_value,current_value,context,actor)
    values(case when new.archived then 'ARCHIVE' when tg_op='INSERT' then 'REGISTER' else 'CHANGE' end,
        new.id,new.code,to_jsonb(old)::text,to_jsonb(new)::text,
        jsonb_build_object('before',(select to_jsonb(t) from access_tree t where t.id=new.id limit 1),'reason',new.reason),new.changed_by);
    return new;
end $$;
create trigger access_change before insert or update on access_devices for each row execute function access_change();

create table access_sources (
    device_id bigint primary key references access_devices,
    host inet not null unique, secret text not null, watch_mac text,
    protocol text not null check(protocol in ('CAPWAP','FDB')),
    period_seconds integer not null check(period_seconds between 30 and 86400),
    enabled boolean not null, revision bigint not null default 1,
    last_attempt timestamptz, last_success timestamptz, state text not null default 'PENDING',
    samples jsonb not null default '{}'
);

alter table access_sources add column missing jsonb not null default '{}';
create table access_jobs (
    id bigserial primary key, device_id bigint not null references access_devices,
    revision bigint not null, actor text not null, created_at timestamptz not null default now(),
    finished_at timestamptz, state text not null default 'PENDING'
);
create index access_job_by_source on access_jobs(device_id,id desc);
create unique index access_job_active on access_jobs(device_id) where finished_at is null;
