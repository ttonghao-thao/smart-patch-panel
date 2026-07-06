create table app_user (
    id bigserial primary key,
    username varchar(64) not null unique,
    password varchar(255) not null,
    name varchar(128) not null,
    role varchar(32) not null default 'ADMIN',
    active boolean not null default true,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table buildings (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null,
    address varchar(255),
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table floors (
    id bigserial primary key,
    building_id bigint references buildings(id) on delete set null,
    name varchar(128) not null,
    floor_no integer not null,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_floors_building_id on floors(building_id);

create table rooms (
    id bigserial primary key,
    floor_id bigint references floors(id) on delete set null,
    code varchar(64) not null,
    name varchar(128) not null,
    room_type varchar(64),
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_rooms_floor_id on rooms(floor_id);

create table racks (
    id bigserial primary key,
    room_id bigint references rooms(id) on delete set null,
    code varchar(64) not null unique,
    name varchar(128) not null,
    capacity_u integer not null default 42,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_racks_room_id on racks(room_id);

create table devices (
    id bigserial primary key,
    rack_id bigint references racks(id) on delete set null,
    name varchar(128) not null,
    device_type varchar(64),
    vendor varchar(128),
    model varchar(128),
    ip_address varchar(64),
    start_u integer not null default 1,
    u_height integer not null default 1,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_devices_rack_id on devices(rack_id);

create table ports (
    id bigserial primary key,
    device_id bigint references devices(id) on delete set null,
    name varchar(128) not null,
    port_type varchar(64),
    speed varchar(64),
    status varchar(32) not null default 'FREE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_ports_device_id on ports(device_id);

create table map_assets (
    id bigserial primary key,
    floor_id bigint references floors(id) on delete set null,
    file_name varchar(255) not null,
    file_url varchar(500) not null,
    content_type varchar(128),
    file_size bigint not null default 0,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_map_assets_floor_id on map_assets(floor_id);

create table info_points (
    id bigserial primary key,
    floor_id bigint references floors(id) on delete set null,
    room_id bigint references rooms(id) on delete set null,
    map_asset_id bigint references map_assets(id) on delete set null,
    code varchar(64) not null unique,
    name varchar(128) not null,
    point_type varchar(64),
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_info_points_floor_id on info_points(floor_id);
create index idx_info_points_room_id on info_points(room_id);

create table links (
    id bigserial primary key,
    cable_code varchar(128) not null,
    source_type varchar(32) not null,
    source_id bigint not null,
    source_label varchar(128),
    target_type varchar(32) not null,
    target_id bigint not null,
    target_label varchar(128),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_links_source on links(source_type, source_id);
create index idx_links_target on links(target_type, target_id);

insert into buildings(code, name, address, remark)
values ('B001', '一号楼', '园区北侧', '默认示例楼栋');

insert into floors(building_id, name, floor_no, remark)
select id, '一层', 1, '默认示例楼层'
from buildings
where code = 'B001';

insert into rooms(floor_id, code, name, room_type, remark)
select id, '101', '弱电间 101', 'MDF', '默认示例房间'
from floors
where name = '一层'
order by id
limit 1;

insert into racks(room_id, code, name, capacity_u, status, remark)
select id, 'RACK-001', '核心机柜', 42, 'ACTIVE', '默认 42U 机柜'
from rooms
where code = '101'
order by id
limit 1;

insert into devices(rack_id, name, device_type, vendor, model, ip_address, start_u, u_height, status)
select id, '核心交换机', 'Switch', 'Demo', 'S5700', '192.168.1.1', 38, 2, 'ACTIVE'
from racks
where code = 'RACK-001'
order by id
limit 1;

insert into ports(device_id, name, port_type, speed, status)
select id, 'GE0/0/1', 'RJ45', '1G', 'USED'
from devices
where name = '核心交换机'
order by id
limit 1;

insert into info_points(floor_id, room_id, code, name, point_type, x_percent, y_percent, status)
select f.id, r.id, 'IP-001', '信息点 001', 'Network', 50.0000, 50.0000, 'ACTIVE'
from floors f
join rooms r on r.floor_id = f.id
where f.name = '一层' and r.code = '101'
order by f.id, r.id
limit 1;

insert into links(cable_code, source_type, source_id, source_label, target_type, target_id, target_label, status)
select 'CABLE-001', 'INFO_POINT', ip.id, '信息点 001', 'PORT', p.id, 'GE0/0/1', 'ACTIVE'
from info_points ip
cross join ports p
where ip.code = 'IP-001' and p.name = 'GE0/0/1'
limit 1;
