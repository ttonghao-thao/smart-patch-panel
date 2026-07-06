create table screen_configs (
    id bigserial primary key,
    config_key varchar(128) not null unique,
    title varchar(128) not null,
    layout_json text,
    theme varchar(64) not null default 'dark',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table room_layouts (
    id bigserial primary key,
    room_id bigint references rooms(id) on delete cascade,
    layout_name varchar(128) not null,
    width numeric(10,2) not null default 12,
    depth numeric(10,2) not null default 8,
    height numeric(10,2) not null default 3,
    camera_json text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(room_id)
);

create table rack_layouts (
    id bigserial primary key,
    room_layout_id bigint references room_layouts(id) on delete cascade,
    rack_id bigint references racks(id) on delete cascade,
    x numeric(10,2) not null default 0,
    y numeric(10,2) not null default 0,
    z numeric(10,2) not null default 0,
    rotation_y numeric(10,2) not null default 0,
    width numeric(10,2) not null default 0.8,
    depth numeric(10,2) not null default 1.1,
    height numeric(10,2) not null default 2.1,
    visual_status varchar(32),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_rack_layouts_room_layout_id on rack_layouts(room_layout_id);

create table campuses (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null,
    map_provider varchar(64) not null default 'leaflet',
    center_lat numeric(12,8) not null default 31.23040000,
    center_lng numeric(12,8) not null default 121.47370000,
    zoom integer not null default 17,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table building_geo (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    building_id bigint references buildings(id) on delete cascade,
    lat numeric(12,8) not null,
    lng numeric(12,8) not null,
    geometry_json text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(building_id)
);

create table ducts (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    code varchar(64) not null,
    name varchar(128) not null,
    lat numeric(12,8) not null,
    lng numeric(12,8) not null,
    duct_type varchar(64),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table cable_paths (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    code varchar(64) not null,
    name varchar(128) not null,
    path_json text not null,
    path_type varchar(64) not null default 'OPTICAL',
    status varchar(32) not null default 'ACTIVE',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table optical_cables (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null,
    start_building_id bigint references buildings(id) on delete set null,
    end_building_id bigint references buildings(id) on delete set null,
    cable_path_id bigint references cable_paths(id) on delete set null,
    capacity integer not null default 12,
    used_cores integer not null default 0,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table fiber_cores (
    id bigserial primary key,
    optical_cable_id bigint references optical_cables(id) on delete cascade,
    core_no integer not null,
    status varchar(32) not null default 'FREE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(optical_cable_id, core_no)
);

create table fiber_core_bindings (
    id bigserial primary key,
    fiber_core_id bigint references fiber_cores(id) on delete cascade,
    static_link_id bigint references static_links(id) on delete set null,
    link_code varchar(128),
    business_name varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table work_orders (
    id bigserial primary key,
    order_no varchar(128) not null unique,
    title varchar(255) not null,
    source_type varchar(64),
    source_id bigint,
    alert_id bigint references alerts(id) on delete set null,
    priority varchar(32) not null default 'medium',
    assignee varchar(128),
    status varchar(32) not null default 'open',
    sla_due_at timestamp,
    close_result varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_work_orders_status on work_orders(status);

create table work_order_logs (
    id bigserial primary key,
    work_order_id bigint references work_orders(id) on delete cascade,
    action varchar(64) not null,
    operator_name varchar(128),
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table inspection_tasks (
    id bigserial primary key,
    task_no varchar(128) not null unique,
    name varchar(128) not null,
    target_type varchar(64),
    target_id bigint,
    assignee varchar(128),
    schedule_rule varchar(128),
    status varchar(32) not null default 'active',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table inspection_records (
    id bigserial primary key,
    task_id bigint references inspection_tasks(id) on delete set null,
    qr_code varchar(128),
    target_type varchar(64),
    target_id bigint,
    result varchar(32) not null default 'normal',
    inspector varchar(128),
    notes varchar(1000),
    checked_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table inspection_exceptions (
    id bigserial primary key,
    record_id bigint references inspection_records(id) on delete cascade,
    title varchar(255) not null,
    severity varchar(32) not null default 'warning',
    status varchar(32) not null default 'open',
    work_order_id bigint references work_orders(id) on delete set null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table analysis_snapshots (
    id bigserial primary key,
    metric_type varchar(64) not null,
    metric_key varchar(128) not null,
    metric_value numeric(18,4) not null default 0,
    bucket_time timestamp not null default now(),
    payload text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_analysis_snapshots_metric on analysis_snapshots(metric_type, bucket_time);

create table capacity_suggestions (
    id bigserial primary key,
    suggestion_type varchar(64) not null,
    title varchar(255) not null,
    content varchar(1000),
    severity varchar(32) not null default 'medium',
    status varchar(32) not null default 'open',
    source_type varchar(64),
    source_id bigint,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table webhook_configs (
    id bigserial primary key,
    name varchar(128) not null,
    endpoint_url varchar(500) not null,
    secret varchar(255),
    enabled boolean not null default true,
    event_types varchar(500),
    retry_policy varchar(128) not null default '3x',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table webhook_deliveries (
    id bigserial primary key,
    webhook_id bigint references webhook_configs(id) on delete cascade,
    event_type varchar(64) not null,
    payload text,
    response_code integer,
    response_body varchar(1000),
    retry_count integer not null default 0,
    status varchar(32) not null default 'pending',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table integration_configs (
    id bigserial primary key,
    integration_type varchar(64) not null,
    name varchar(128) not null,
    endpoint_url varchar(500),
    auth_config text,
    enabled boolean not null default false,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

insert into screen_configs(config_key, title, layout_json, theme)
values ('default', '综合布线运营大屏', '{"widgets":["assets","alerts","dtu","links","fiber","analysis"]}', 'dark');

insert into room_layouts(room_id, layout_name, width, depth, height, camera_json)
select id, name || ' 3D 布局', 12, 8, 3, '{"x":6,"y":5,"z":9}'
from rooms
order by id
limit 1;

insert into rack_layouts(room_layout_id, rack_id, x, y, z, rotation_y, visual_status)
select rl.id, r.id, 2.5, 0, 2.8, 0, r.status
from room_layouts rl
join racks r on r.room_id = rl.room_id
order by r.id
limit 1;

insert into campuses(code, name, center_lat, center_lng, zoom, remark)
values ('CAMPUS-001', '默认园区', 31.23040000, 121.47370000, 17, '三期 GIS 示例园区');

insert into building_geo(campus_id, building_id, lat, lng, geometry_json)
select c.id, b.id, 31.23040000, 121.47370000, '{"type":"Point"}'
from campuses c
cross join lateral (
    select id
    from buildings
    order by id
    limit 1
) b
where c.code = 'CAMPUS-001'
limit 1;

insert into ducts(campus_id, code, name, lat, lng, duct_type, status)
select c.id, seed.code, seed.name, seed.lat, seed.lng, seed.duct_type, seed.status
from campuses c
cross join (
    values
    ('DUCT-001', '1号管井', 31.23075000, 121.47325000, 'MANHOLE', 'ACTIVE'),
    ('DUCT-002', '2号管井', 31.23010000, 121.47410000, 'MANHOLE', 'ACTIVE')
) as seed(code, name, lat, lng, duct_type, status)
where c.code = 'CAMPUS-001';

insert into cable_paths(campus_id, code, name, path_json, path_type, status)
select c.id, 'PATH-001', '默认光缆路径', '[[31.23075000,121.47325000],[31.23040000,121.47370000],[31.23010000,121.47410000]]', 'OPTICAL', 'ACTIVE'
from campuses c
where c.code = 'CAMPUS-001';

insert into optical_cables(code, name, start_building_id, end_building_id, cable_path_id, capacity, used_cores, status)
select 'OC-001', '默认园区光缆', b.id, b.id, cp.id, 12, 2, 'ACTIVE'
from cable_paths cp
cross join lateral (
    select id
    from buildings
    order by id
    limit 1
) b
where cp.code = 'PATH-001'
limit 1;

insert into fiber_cores(optical_cable_id, core_no, status, remark)
select oc.id, series.core_no, case when series.core_no <= 2 then 'USED' else 'FREE' end, '示例纤芯'
from optical_cables oc
cross join generate_series(1, 12) as series(core_no)
where oc.code = 'OC-001';

insert into fiber_core_bindings(fiber_core_id, static_link_id, link_code, business_name)
select fc.id, sl.id, sl.link_code, '跨楼栋示例链路'
from fiber_cores fc
left join static_links sl on sl.link_code = 'SL-001'
where fc.core_no = 1
limit 1;

insert into inspection_tasks(task_no, name, target_type, target_id, assignee, schedule_rule, status)
select 'INS-001', '核心机柜巡检', 'RACK', id, 'admin', 'weekly', 'active'
from racks
order by id
limit 1;

insert into capacity_suggestions(suggestion_type, title, content, severity, status, source_type)
values ('PORT_CAPACITY', '端口容量关注', '端口使用率接近扩容阈值时系统将生成扩容建议。', 'medium', 'open', 'PORT');

insert into webhook_configs(name, endpoint_url, enabled, event_types, retry_policy)
values ('默认告警推送', 'https://example.invalid/webhook', false, 'ALERT_CREATED,WORK_ORDER_CLOSED,DTU_OFFLINE', '3x');

insert into integration_configs(integration_type, name, endpoint_url, enabled, remark)
values
('CMDB', 'CMDB 预留接口', null, false, '预留资产同步配置'),
('ITSM', 'ITSM 预留接口', null, false, '预留工单同步配置'),
('LDAP', 'LDAP 预留接口', null, false, '预留统一认证配置');
