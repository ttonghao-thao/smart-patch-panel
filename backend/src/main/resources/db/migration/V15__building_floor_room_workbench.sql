alter table buildings
    add column if not exists floor_count integer not null default 1;

alter table rooms
    add column if not exists normal_room boolean not null default true,
    add column if not exists wiring_room boolean not null default false;

update rooms
set normal_room = true
where room_type is null
   or upper(room_type) like '%NORMAL%'
   or room_type in ('普通房间', '普通', '办公室');

update rooms
set wiring_room = true
where upper(coalesce(room_type, '')) like '%WIRING%'
   or room_type in ('配线间', '弱电间', '机房');

update rooms
set room_type = case
    when normal_room = true and wiring_room = true then 'NORMAL,WIRING'
    when wiring_room = true then 'WIRING'
    else 'NORMAL'
end;

create table if not exists floor_plan_markers (
    id bigserial primary key,
    floor_id bigint not null references floors(id) on delete cascade,
    marker_type varchar(32) not null,
    label varchar(128),
    x_percent numeric(8,4) not null,
    y_percent numeric(8,4) not null,
    target_type varchar(64),
    target_id bigint,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_floor_plan_markers_type check (marker_type in ('INFO_POINT', 'NORMAL_ROOM', 'WIRING_ROOM')),
    constraint ck_floor_plan_markers_x check (x_percent >= 0 and x_percent <= 100),
    constraint ck_floor_plan_markers_y check (y_percent >= 0 and y_percent <= 100)
);

create index if not exists idx_floor_plan_markers_floor_id on floor_plan_markers(floor_id);
