create table import_jobs (
    id bigserial primary key,
    module varchar(64) not null,
    file_name varchar(255),
    status varchar(32) not null default 'PENDING',
    total_count integer not null default 0,
    success_count integer not null default 0,
    failure_count integer not null default 0,
    operator_name varchar(128),
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table import_failures (
    id bigserial primary key,
    job_id bigint references import_jobs(id) on delete cascade,
    row_no integer not null,
    source_payload text,
    error_message varchar(1000) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_import_failures_job_id on import_failures(job_id);

create table export_jobs (
    id bigserial primary key,
    module varchar(64) not null,
    status varchar(32) not null default 'PENDING',
    file_name varchar(255),
    file_url varchar(500),
    parameters text,
    operator_name varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table qr_batch_jobs (
    id bigserial primary key,
    module varchar(64) not null,
    status varchar(32) not null default 'PENDING',
    item_count integer not null default 0,
    file_name varchar(255),
    operator_name varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table info_point_profiles (
    id bigserial primary key,
    info_point_id bigint references info_points(id) on delete cascade,
    person_name varchar(128),
    phone varchar(64),
    department varchar(128),
    ip_address varchar(64),
    mac_address varchar(64),
    employee_no varchar(64),
    search_text text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(info_point_id)
);
create index idx_info_point_profiles_search on info_point_profiles using gin(to_tsvector('simple', coalesce(search_text, '')));

create table static_links (
    id bigserial primary key,
    link_code varchar(128) not null unique,
    name varchar(128) not null,
    info_point_id bigint references info_points(id) on delete set null,
    owner_department varchar(128),
    start_label varchar(128),
    end_label varchar(128),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table static_link_nodes (
    id bigserial primary key,
    static_link_id bigint references static_links(id) on delete cascade,
    node_order integer not null,
    node_type varchar(64) not null,
    ref_id bigint,
    label varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_static_link_nodes_link_id on static_link_nodes(static_link_id);

create table static_link_segments (
    id bigserial primary key,
    static_link_id bigint references static_links(id) on delete cascade,
    from_node_id bigint references static_link_nodes(id) on delete cascade,
    to_node_id bigint references static_link_nodes(id) on delete cascade,
    cable_code varchar(128),
    medium varchar(64),
    status varchar(32) not null default 'ACTIVE',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_static_link_segments_link_id on static_link_segments(static_link_id);

create table dynamic_link_events (
    id bigserial primary key,
    event_type varchar(64) not null,
    source_type varchar(64),
    source_id bigint,
    source_label varchar(128),
    target_type varchar(64),
    target_id bigint,
    target_label varchar(128),
    dtu_id bigint,
    rack_id bigint,
    payload text,
    process_status varchar(32) not null default 'PROCESSED',
    event_time timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table dynamic_links (
    id bigserial primary key,
    source_type varchar(64) not null,
    source_id bigint not null,
    source_label varchar(128),
    target_type varchar(64) not null,
    target_id bigint not null,
    target_label varchar(128),
    status varchar(32) not null default 'CONNECTED',
    last_event_id bigint references dynamic_link_events(id) on delete set null,
    connected_at timestamp,
    disconnected_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_dynamic_links_source on dynamic_links(source_type, source_id);
create index idx_dynamic_links_target on dynamic_links(target_type, target_id);

create table link_comparisons (
    id bigserial primary key,
    static_link_id bigint references static_links(id) on delete set null,
    dynamic_link_id bigint references dynamic_links(id) on delete set null,
    result_type varchar(64) not null,
    message varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table dtu_controllers (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null,
    ip_address varchar(64),
    serial_no varchar(128),
    firmware_version varchar(64),
    online_status varchar(32) not null default 'OFFLINE',
    heartbeat_time timestamp,
    alarm_status varchar(32) not null default 'NORMAL',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table dtu_bindings (
    id bigserial primary key,
    dtu_id bigint references dtu_controllers(id) on delete cascade,
    rack_id bigint references racks(id) on delete set null,
    device_id bigint references devices(id) on delete set null,
    patch_panel_name varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table dtu_heartbeats (
    id bigserial primary key,
    dtu_id bigint references dtu_controllers(id) on delete cascade,
    online_status varchar(32) not null,
    message varchar(500),
    heartbeat_time timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table commands (
    id bigserial primary key,
    command_no varchar(128) not null unique,
    command_type varchar(64) not null,
    target_type varchar(64),
    target_id bigint,
    payload text,
    status varchar(32) not null default 'pending',
    result_message varchar(1000),
    issued_by varchar(128),
    started_at timestamp,
    finished_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table command_logs (
    id bigserial primary key,
    command_id bigint references commands(id) on delete cascade,
    status varchar(32) not null,
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table alerts (
    id bigserial primary key,
    alert_no varchar(128) not null unique,
    alert_type varchar(64) not null,
    severity varchar(32) not null default 'warning',
    source_type varchar(64),
    source_id bigint,
    title varchar(255) not null,
    content varchar(1000),
    status varchar(32) not null default 'unhandled',
    handler varchar(128),
    first_seen_at timestamp not null default now(),
    last_seen_at timestamp not null default now(),
    handled_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_alerts_status on alerts(status);

create table alert_events (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    event_type varchar(64) not null,
    operator_name varchar(128),
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table report_snapshots (
    id bigserial primary key,
    report_type varchar(64) not null,
    title varchar(128) not null,
    payload text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table device_brands (
    id bigserial primary key,
    name varchar(128) not null unique,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table device_models (
    id bigserial primary key,
    brand_id bigint references device_brands(id) on delete set null,
    name varchar(128) not null,
    device_category varchar(64),
    panel_image_url varchar(500),
    port_count integer not null default 0,
    u_height integer not null default 1,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table device_model_ports (
    id bigserial primary key,
    model_id bigint references device_models(id) on delete cascade,
    port_name varchar(128) not null,
    port_type varchar(64),
    port_order integer not null,
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

alter table devices add column if not exists model_id bigint references device_models(id) on delete set null;

create table snmp_profiles (
    id bigserial primary key,
    name varchar(128) not null,
    version varchar(32) not null default 'v2c',
    community varchar(128),
    target_range varchar(128),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table scan_jobs (
    id bigserial primary key,
    scan_type varchar(64) not null,
    target_range varchar(128),
    status varchar(32) not null default 'pending',
    total_count integer not null default 0,
    success_count integer not null default 0,
    failure_count integer not null default 0,
    started_at timestamp,
    finished_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table scan_results (
    id bigserial primary key,
    job_id bigint references scan_jobs(id) on delete cascade,
    ip_address varchar(64),
    mac_address varchar(64),
    hostname varchar(128),
    device_name varchar(128),
    port_name varchar(128),
    vlan varchar(64),
    source varchar(64),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

insert into dtu_controllers(code, name, ip_address, serial_no, firmware_version, online_status, heartbeat_time, alarm_status)
values ('DTU-001', '默认 DTU 控制器', '192.168.1.200', 'DTU-DEMO-001', '1.0.0', 'ONLINE', now(), 'NORMAL');

insert into static_links(link_code, name, info_point_id, owner_department, start_label, end_label, status)
values (
    'SL-001',
    '默认静态链路',
    (select id from info_points where code = 'IP-001' order by id limit 1),
    '信息中心',
    'IP-001',
    'GE0/0/1',
    'ACTIVE'
);

insert into static_link_nodes(static_link_id, node_order, node_type, ref_id, label)
select sl.id, node_order, node_type, ref_id, label
from static_links sl
cross join (
    values
    (1, 'INFO_POINT', (select id from info_points where code = 'IP-001' order by id limit 1), '信息点 IP-001'),
    (2, 'IDF_PATCH_PORT', null::bigint, '信息配线架端口 A-01'),
    (3, 'SWITCH_PATCH_PORT', null::bigint, '交换机配线架端口 S-01'),
    (4, 'SWITCH_PORT', (select id from ports where name = 'GE0/0/1' order by id limit 1), '交换机端口 GE0/0/1')
) as seed(node_order, node_type, ref_id, label)
where sl.link_code = 'SL-001';

insert into static_link_segments(static_link_id, from_node_id, to_node_id, cable_code, medium, status)
select sl.id, from_node.id, to_node.id, segment.cable_code, 'copper', 'ACTIVE'
from static_links sl
join (
    values
    (1, 2, 'CABLE-001-A'),
    (2, 3, 'PATCH-001'),
    (3, 4, 'CABLE-001-B')
) as segment(from_order, to_order, cable_code) on true
join static_link_nodes from_node on from_node.static_link_id = sl.id and from_node.node_order = segment.from_order
join static_link_nodes to_node on to_node.static_link_id = sl.id and to_node.node_order = segment.to_order
where sl.link_code = 'SL-001';
