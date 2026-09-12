-- smart-patch-panel final schema baseline
--
-- This migration is intentionally for brand-new, empty PostgreSQL databases.
-- It contains the original baseline followed by the former V2-V17 sections in
-- their confirmed execution order. Those sections intentionally preserve the
-- same cleanup and initialization behavior; this file is not an upgrade path.
-- It never creates demo business assets. Runtime bootstrap creates the
-- administrator and environment MQTT configuration; MQTT REGISTER and user
-- actions create business assets.

create table app_user (
    id bigserial primary key,
    username varchar(64) not null unique,
    password varchar(255) not null,
    name varchar(128) not null,
    role varchar(32) not null default 'ADMIN',
    active boolean not null default true,
    password_change_required boolean not null default false,
    email varchar(255),
    phone varchar(64),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_app_user_role check (role in ('SUPER_ADMIN', 'ADMIN')),
    constraint ck_app_user_super_admin_identity check (role <> 'SUPER_ADMIN' or lower(username) = 'admin')
);
create unique index uk_app_user_single_super_admin on app_user (role) where role = 'SUPER_ADMIN';

create table nms_customers (
    id bigserial primary key,
    customer_code varchar(128) not null unique,
    customer_name varchar(128) not null,
    contact_name varchar(128),
    contact_phone varchar(64),
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table buildings (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null unique,
    address varchar(255),
    floor_count integer not null default 1,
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
create unique index uk_floors_building_floor_no on floors(building_id, floor_no);

create table rooms (
    id bigserial primary key,
    floor_id bigint references floors(id) on delete set null,
    code varchar(64) not null,
    name varchar(128) not null,
    room_type varchar(64),
    normal_room boolean not null default true,
    wiring_room boolean not null default false,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_rooms_exactly_one_type check (normal_room <> wiring_room)
);
create index idx_rooms_floor_id on rooms(floor_id);
create unique index uk_rooms_floor_code_ci on rooms(floor_id, lower(code))
    where floor_id is not null and code is not null and btrim(code) <> '';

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

create table racks (
    id bigserial primary key,
    room_id bigint references rooms(id) on delete set null,
    code varchar(64) not null unique,
    name varchar(128) not null,
    capacity_u integer not null default 42,
    status varchar(32) not null default 'ACTIVE',
    rack_side varchar(16) not null default 'CENTER',
    display_order integer not null default 0,
    width_mm integer not null default 600,
    depth_mm integer not null default 1000,
    height_mm integer not null default 2000,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_racks_capacity_u check (capacity_u between 1 and 60)
);
create index idx_racks_room_id on racks(room_id);

create table device_brands (
    id bigserial primary key,
    code varchar(64) not null,
    name varchar(128) not null,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_device_brands_code_not_blank check (btrim(code) <> ''),
    constraint ck_device_brands_name_not_blank check (btrim(name) <> '')
);
create unique index uk_device_brands_code_ci on device_brands(lower(code));
create unique index uk_device_brands_name_ci on device_brands(lower(name));

create table device_models (
    id bigserial primary key,
    brand_id bigint not null references device_brands(id) on delete restrict,
    model_code varchar(128) not null,
    device_category varchar(64) not null,
    panel_image_url varchar(500),
    panel_layout varchar(64),
    port_count integer not null default 0,
    u_height integer not null default 1,
    system_default boolean not null default false,
    standard_width integer not null default 1000,
    standard_height integer not null default 120,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_device_models_model_code_not_blank check (btrim(model_code) <> ''),
    constraint ck_device_models_device_category check (device_category in ('SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU')),
    constraint ck_device_models_u_height check (u_height > 0),
    constraint ck_device_models_port_count check (port_count >= 0)
);
create unique index uk_device_models_model_code_ci on device_models(lower(model_code));

create table device_model_ports (
    id bigserial primary key,
    model_id bigint references device_models(id) on delete cascade,
    port_name varchar(128) not null,
    port_type varchar(64),
    port_order integer not null,
    row_no integer not null default 1,
    col_no integer,
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    width_percent numeric(8,4) not null default 2.4000,
    height_percent numeric(8,4) not null default 18.0000,
    indicator_x_percent numeric(8,4),
    indicator_y_percent numeric(8,4),
    indicator_size_percent numeric(8,4),
    visual_role varchar(32) not null default 'PORT',
    original_width integer not null default 2172,
    original_height integer not null default 724,
    x_px numeric(12,2),
    y_px numeric(12,2),
    width_px numeric(12,2),
    height_px numeric(12,2),
    x_ratio numeric(12,8),
    y_ratio numeric(12,8),
    width_ratio numeric(12,8),
    height_ratio numeric(12,8),
    status varchar(32) not null default 'TEMPLATE',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table devices (
    id bigserial primary key,
    rack_id bigint references racks(id) on delete set null,
    device_id varchar(32) not null,
    device_type varchar(64),
    vendor varchar(128),
    model varchar(128),
    model_id bigint references device_models(id) on delete set null,
    ip_address varchar(64),
    serial_no varchar(128),
    snmp_version varchar(32),
    snmp_community varchar(128),
    start_u integer,
    u_height integer,
    depth_mm integer,
    source_type varchar(16) not null default 'MANUAL',
    customer_id varchar(128),
    profile_status varchar(24) not null default 'READY',
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_devices_device_id_not_blank check (btrim(device_id) <> ''),
    constraint ck_devices_source_type check (source_type in ('MANUAL', 'MQTT')),
    constraint ck_devices_profile_status check (profile_status in ('PENDING_MODEL', 'READY'))
);
create index idx_devices_rack_id on devices(rack_id);
create unique index uk_devices_manual_device_id on devices(device_id) where source_type = 'MANUAL';
create unique index uk_devices_mqtt_identity on devices(customer_id, device_type, device_id) where source_type = 'MQTT';
create index idx_devices_source_profile on devices(source_type, profile_status, device_type);

create table ports (
    id bigserial primary key,
    device_id bigint references devices(id) on delete set null,
    model_port_id bigint references device_model_ports(id) on delete set null,
    port_id integer not null,
    port_name varchar(128) not null,
    port_type varchar(64),
    speed varchar(64),
    status varchar(32) not null default 'FREE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_ports_port_id_positive check (port_id > 0)
);
create index idx_ports_device_id on ports(device_id);
create index idx_ports_model_port_id on ports(model_port_id);
create unique index uk_ports_device_business_port on ports(device_id, port_id);
create unique index uk_ports_device_model_port on ports(device_id, model_port_id) where model_port_id is not null;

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
    location varchar(255),
    importance_level varchar(32) not null default 'NORMAL',
    service_type varchar(32) not null default 'DATA',
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_info_points_floor_id on info_points(floor_id);
create index idx_info_points_room_id on info_points(room_id);
create index idx_info_points_room_floor on info_points(room_id, floor_id);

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
create unique index uk_info_point_profiles_mac on info_point_profiles(lower(mac_address))
    where mac_address is not null and trim(mac_address) <> '';

create table floor_plan_markers (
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
create index idx_floor_plan_markers_floor_id on floor_plan_markers(floor_id);
create index idx_floor_plan_markers_room_target on floor_plan_markers(target_type, target_id);
create index idx_floor_plan_markers_room_type on floor_plan_markers(floor_id, marker_type, target_type, target_id);
create unique index uk_floor_plan_room_marker_once on floor_plan_markers(floor_id, target_id)
    where target_type = 'ROOM' and marker_type in ('NORMAL_ROOM', 'WIRING_ROOM') and target_id is not null;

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

create table dtu_controllers (
    id bigserial primary key,
    code varchar(64) not null,
    name varchar(128) not null,
    customer_id varchar(128) not null,
    device_id bigint references devices(id) on delete set null,
    rack_id bigint references racks(id) on delete set null,
    ip_address varchar(64),
    serial_no varchar(128),
    firmware_version varchar(64),
    hardware_version varchar(64),
    panel_count integer,
    network_type varchar(32),
    signal_strength integer,
    uptime_ms bigint,
    online_status varchar(32) not null default 'OFFLINE',
    heartbeat_time timestamp,
    last_presence_at timestamp,
    offline_at timestamp,
    offline_reason varchar(64),
    last_status_timestamp bigint,
    alarm_status varchar(32) not null default 'NORMAL',
    mqtt_connected boolean not null default false,
    rs485_status varchar(32),
    panel_online integer not null default 0,
    panel_offline integer not null default 0,
    last_register_at timestamp,
    location varchar(255),
    u_position integer,
    record_source varchar(32) not null default 'MQTT',
    discovery_request_id varchar(128),
    discovered_at timestamp,
    archived boolean not null default false,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_dtu_controllers_record_source check (record_source in ('MQTT', 'ARCHIVED'))
);
create unique index uk_dtu_controllers_customer_code on dtu_controllers(customer_id, code);
create index idx_dtu_controllers_customer_code on dtu_controllers(customer_id, code);
create index idx_dtu_controllers_rack_id on dtu_controllers(rack_id);
create index idx_dtu_controllers_online_status on dtu_controllers(online_status, alarm_status);
create index idx_dtu_controllers_presence on dtu_controllers(online_status, last_presence_at) where archived = false;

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

create table dtu_panels (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    device_id bigint references devices(id) on delete set null,
    panel_id varchar(128) not null,
    address integer,
    position integer,
    online boolean not null default false,
    active boolean not null default true,
    last_poll_time timestamp,
    last_seen_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(dtu_id, panel_id)
);
create index idx_dtu_panels_panel_id on dtu_panels(panel_id);
create index idx_dtu_panels_online on dtu_panels(online);
create index idx_dtu_panels_device_id on dtu_panels(device_id);

create table dtu_port_states (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    panel_id varchar(128) not null,
    port_id integer not null,
    status varchar(32) not null default 'UNKNOWN',
    jumper_uid varchar(32),
    previous_jumper_uid varchar(32),
    last_event_id varchar(128),
    raw_dtu_status varchar(64) not null default 'UNKNOWN',
    physical_status varchar(64) not null default 'UNKNOWN',
    compliance_status varchar(64) not null default 'UNKNOWN',
    active_alarm_type varchar(128),
    alarm_active boolean not null default false,
    last_payload_timestamp bigint,
    last_seen_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(dtu_id, panel_id, port_id)
);
create index idx_dtu_port_states_status on dtu_port_states(status);
create index idx_dtu_port_states_jumper_uid on dtu_port_states(jumper_uid);

create table dtu_env_readings (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    temperature numeric(10,2),
    humidity numeric(10,2),
    sensor_update_time timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_dtu_env_readings_dtu_time on dtu_env_readings(dtu_id, sensor_update_time desc);
create index idx_dtu_env_readings_created_time on dtu_env_readings(created_at desc);

create table dtu_status_metric_readings (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    customer_id varchar(128),
    cpu_usage numeric(5,2),
    memory_usage numeric(5,2),
    hardware_temperature numeric(10,2),
    network_status varchar(32),
    mqtt_connected boolean,
    rs485_status varchar(32),
    panel_online integer,
    panel_offline integer,
    msg_id varchar(128),
    sample_time timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_dtu_status_metric_readings_dtu_time on dtu_status_metric_readings(dtu_id, sample_time desc);
create index idx_dtu_status_metric_readings_customer_time on dtu_status_metric_readings(customer_id, sample_time desc);

create table mqtt_client_configs (
    id bigserial primary key,
    config_name varchar(128) not null,
    broker_uri varchar(255) not null,
    client_id varchar(128) not null,
    username varchar(128),
    password varchar(255),
    root_topic varchar(128) not null default '线架系统',
    customer_id varchar(64),
    customer_type integer not null default 1,
    qos integer not null default 1,
    keep_alive_seconds integer not null default 60,
    clean_session boolean not null default true,
    tls_enabled boolean not null default false,
    enabled boolean not null default false,
    status varchar(32) not null default 'INACTIVE',
    connection_status varchar(16) not null default 'UNKNOWN',
    last_tested_at timestamp,
    last_test_message text,
    remark text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_client_configs_qos check (qos between 0 and 2),
    constraint chk_mqtt_client_configs_keep_alive check (keep_alive_seconds between 10 and 300),
    constraint chk_mqtt_client_configs_customer_type check (customer_type in (0, 1)),
    constraint chk_mqtt_client_configs_client_id_not_blank check (btrim(client_id) <> ''),
    constraint chk_mqtt_client_configs_connection_status check (connection_status in ('UNKNOWN', 'NORMAL', 'ABNORMAL'))
);
create unique index uk_mqtt_client_configs_client_id_broker on mqtt_client_configs(lower(client_id), broker_uri);
create unique index uk_mqtt_client_configs_single_default on mqtt_client_configs(customer_type) where customer_type = 0;
create unique index uk_mqtt_client_configs_single_active on mqtt_client_configs((enabled)) where enabled = true;

create table mqtt_messages (
    id bigserial primary key,
    topic varchar(500) not null,
    msg_id varchar(128),
    customer_id varchar(128),
    dtu_code varchar(128),
    message_type varchar(64) not null,
    direction varchar(16) not null,
    payload jsonb not null,
    processed_status varchar(32) not null default 'PROCESSED',
    error_message varchar(1000),
    received_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create unique index uk_mqtt_messages_customer_dtu_msg_id
    on mqtt_messages(coalesce(customer_id, ''), coalesce(dtu_code, ''), msg_id) where msg_id is not null;
create index idx_mqtt_messages_dtu_type on mqtt_messages(dtu_code, message_type, received_at desc);
create index idx_mqtt_messages_topic_time on mqtt_messages(topic, received_at desc);

create table mqtt_inbound_inbox (
    id bigserial primary key,
    topic varchar(500) not null,
    raw_payload text not null,
    qos integer not null default 0,
    retained boolean not null default false,
    duplicate_message boolean not null default false,
    customer_id varchar(128),
    dtu_code varchar(128),
    msg_id varchar(128),
    message_type varchar(64),
    processing_status varchar(32) not null default 'RECEIVED',
    retry_count integer not null default 0,
    last_error varchar(2000),
    received_at timestamp not null default now(),
    processed_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_inbound_inbox_status check (processing_status in ('RECEIVED', 'WAITING_DTU', 'RETRYING', 'PROCESSED', 'DUPLICATE', 'FAILED'))
);
create index idx_mqtt_inbound_inbox_status_identity on mqtt_inbound_inbox(processing_status, customer_id, dtu_code, received_at);
create index idx_mqtt_inbound_inbox_received on mqtt_inbound_inbox(received_at desc);

create table mqtt_discovery_requests (
    request_id varchar(128) primary key,
    topic varchar(500) not null,
    customer_id varchar(128),
    status varchar(32) not null default 'PUBLISHING',
    response_count integer not null default 0,
    published_at timestamp,
    expires_at timestamp not null,
    last_response_at timestamp,
    error_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_discovery_request_status check (status in ('PUBLISHING', 'PUBLISHED', 'RESPONDED', 'FAILED'))
);
create index idx_mqtt_discovery_requests_created on mqtt_discovery_requests(created_at desc);

create table mqtt_discovery_responses (
    id bigserial primary key,
    request_id varchar(128) not null references mqtt_discovery_requests(request_id) on delete cascade,
    customer_id varchar(128) not null,
    dtu_code varchar(128) not null,
    register_msg_id varchar(128) not null,
    responded_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(request_id, customer_id, dtu_code)
);
create index idx_mqtt_discovery_responses_request on mqtt_discovery_responses(request_id, responded_at);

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
    mqtt_msg_id varchar(128),
    customer_id varchar(128),
    dtu_code varchar(128),
    target_panel_id varchar(128),
    error_code integer,
    error_message varchar(1000),
    published_at timestamp,
    responded_at timestamp,
    started_at timestamp,
    finished_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_commands_mqtt_msg_id on commands(mqtt_msg_id);
create index idx_commands_dtu_code_status on commands(dtu_code, status);
create index idx_commands_status_type on commands(status, command_type);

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
    lifecycle_status varchar(32) not null default 'ACTIVE',
    merge_key varchar(255),
    occurrence_count integer not null default 1,
    recovered_at timestamp,
    closed_at timestamp,
    location_summary varchar(1000),
    last_payload jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_alerts_status on alerts(status);
create index idx_alerts_status_severity on alerts(status, severity);
create index idx_alerts_type_last_seen on alerts(alert_type, last_seen_at desc);
create unique index uk_alerts_active_merge_key on alerts(merge_key)
    where lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING') and merge_key is not null;

create table alert_events (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    event_type varchar(64) not null,
    operator_name varchar(128),
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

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

create table nms_mib_profiles (
    id bigserial primary key,
    vendor varchar(64) not null,
    profile_name varchar(128) not null,
    sys_object_id_prefix varchar(128),
    capability_json jsonb not null default '{}'::jsonb,
    port_status_oids jsonb not null default '{}'::jsonb,
    mac_table_oids jsonb not null default '{}'::jsonb,
    lldp_oids jsonb not null default '{}'::jsonb,
    vct_oids jsonb not null default '{}'::jsonb,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(vendor, profile_name)
);

create table nms_switches (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    switch_code varchar(128) not null unique,
    switch_name varchar(128) not null,
    mgmt_ip varchar(64) not null,
    vendor varchar(64),
    model varchar(128),
    sys_name varchar(128),
    sys_descr varchar(1000),
    sys_object_id varchar(128),
    snmp_version varchar(16) not null default 'v2c',
    snmp_community varchar(128),
    snmp_profile_id bigint references snmp_profiles(id) on delete set null,
    mib_profile_id bigint references nms_mib_profiles(id) on delete set null,
    rack_id bigint references racks(id) on delete set null,
    u_position integer,
    online_status varchar(32) not null default 'UNKNOWN',
    last_poll_time timestamp,
    polling_enabled boolean not null default true,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_switches_customer on nms_switches(customer_id);
create index idx_nms_switches_ip on nms_switches(mgmt_ip);
create index idx_nms_switches_status on nms_switches(online_status);

create table nms_switch_ports (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    switch_id bigint not null references nms_switches(id) on delete cascade,
    if_index integer,
    if_name varchar(128),
    if_descr varchar(255),
    port_no varchar(64),
    port_type varchar(64) not null default 'RJ45',
    admin_status varchar(32) not null default 'UNKNOWN',
    oper_status varchar(32) not null default 'UNKNOWN',
    speed_mbps bigint,
    vlan_id integer,
    lldp_remote varchar(255),
    mac_count integer not null default 0,
    last_mac varchar(64),
    last_poll_time timestamp,
    status varchar(32) not null default 'UNKNOWN',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(switch_id, if_index),
    unique(switch_id, if_name)
);
create index idx_nms_switch_ports_status on nms_switch_ports(status);
create index idx_nms_switch_ports_oper on nms_switch_ports(oper_status);

create table nms_patch_panels (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    panel_code varchar(128) not null unique,
    panel_name varchar(128) not null,
    panel_uid varchar(128),
    dtu_id bigint references dtu_controllers(id) on delete set null,
    rack_id bigint references racks(id) on delete set null,
    device_id bigint references devices(id) on delete set null,
    model_id bigint references device_models(id) on delete set null,
    panel_type varchar(64) not null default 'ELECTRONIC_PATCH_PANEL',
    port_count integer not null default 24,
    u_position integer,
    modbus_address integer,
    chain_position integer,
    online_status varchar(32) not null default 'UNKNOWN',
    rs485_status varchar(32) not null default 'UNKNOWN',
    last_poll_time timestamp,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_patch_panels_dtu on nms_patch_panels(dtu_id);
create index idx_nms_patch_panels_rack on nms_patch_panels(rack_id);

create table nms_dtu_rs485_nodes (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    bus_no integer not null default 1,
    patch_panel_id bigint references nms_patch_panels(id) on delete set null,
    panel_id varchar(128) not null,
    panel_uid varchar(128),
    modbus_address integer,
    chain_position integer not null default 1,
    cabinet_id bigint references racks(id) on delete set null,
    u_position integer,
    online boolean not null default false,
    last_poll_time timestamp,
    status varchar(32) not null default 'UNKNOWN',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(dtu_id, bus_no, panel_id),
    unique(dtu_id, bus_no, chain_position)
);
create index idx_nms_rs485_dtu_position on nms_dtu_rs485_nodes(dtu_id, bus_no, chain_position);
create index idx_nms_rs485_panel_id on nms_dtu_rs485_nodes(panel_id);

create table nms_patch_panel_ports (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    patch_panel_id bigint references nms_patch_panels(id) on delete cascade,
    dtu_id bigint references dtu_controllers(id) on delete set null,
    panel_id varchar(128) not null,
    port_no integer not null,
    port_label varchar(128),
    expected_jumper_uid varchar(128),
    actual_jumper_uid varchar(128),
    raw_dtu_status varchar(64) not null default 'UNKNOWN',
    physical_status varchar(64) not null default 'UNKNOWN',
    compliance_status varchar(64) not null default 'UNKNOWN',
    active_alarm_type varchar(128),
    alarm_active boolean not null default false,
    last_event_type varchar(128),
    last_event_id varchar(128),
    last_payload_timestamp bigint,
    last_seen_at timestamp,
    status varchar(32) not null default 'UNKNOWN',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(panel_id, port_no)
);
create index idx_nms_panel_ports_panel on nms_patch_panel_ports(panel_id, port_no);
create index idx_nms_panel_ports_status on nms_patch_panel_ports(physical_status, compliance_status);
create index idx_nms_panel_ports_jumper on nms_patch_panel_ports(actual_jumper_uid, expected_jumper_uid);

create table nms_jumpers (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    jumper_uid varchar(128) not null unique,
    jumper_code varchar(128),
    jumper_type varchar(64),
    color varchar(64),
    length_cm integer,
    status varchar(32) not null default 'FREE',
    last_seen_panel_id varchar(128),
    last_seen_port_no integer,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table nms_port_relations (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    relation_code varchar(128) not null unique,
    info_point_id bigint references info_points(id) on delete set null,
    patch_panel_id bigint references nms_patch_panels(id) on delete set null,
    patch_panel_port_id bigint references nms_patch_panel_ports(id) on delete set null,
    switch_id bigint references nms_switches(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    expected_jumper_uid varchar(128),
    port_role varchar(64) not null default 'NORMAL_TERMINAL',
    mac_policy varchar(64) not null default 'STRICT_SINGLE',
    mac_limit integer not null default 1,
    vlan_id integer,
    relation_status varchar(64) not null default 'PLANNED',
    last_evaluated_at timestamp,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_port_relations_info_point on nms_port_relations(info_point_id);
create index idx_nms_port_relations_panel_port on nms_port_relations(patch_panel_port_id);
create index idx_nms_port_relations_switch_port on nms_port_relations(switch_port_id);
create index idx_nms_port_relations_status on nms_port_relations(relation_status);

create table nms_terminal_macs (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    relation_id bigint references nms_port_relations(id) on delete cascade,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    mac_address varchar(64) not null,
    ip_address varchar(64),
    hostname varchar(128),
    department varchar(128),
    owner_name varchar(128),
    baseline boolean not null default false,
    first_seen_at timestamp,
    last_seen_at timestamp,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_terminal_macs_mac on nms_terminal_macs(mac_address);
create index idx_nms_terminal_macs_relation on nms_terminal_macs(relation_id);

create table nms_mac_snapshots (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    switch_id bigint references nms_switches(id) on delete cascade,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    mac_address varchar(64) not null,
    vlan_id integer,
    snapshot_time timestamp not null default now(),
    source varchar(64) not null default 'SNMP',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_mac_snapshots_time on nms_mac_snapshots(snapshot_time desc);
create index idx_nms_mac_snapshots_switch_port on nms_mac_snapshots(switch_port_id);

create table nms_mac_events (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    relation_id bigint references nms_port_relations(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    event_type varchar(64) not null,
    mac_address varchar(64) not null,
    previous_switch_port_id bigint,
    message varchar(1000),
    event_time timestamp not null default now(),
    status varchar(32) not null default 'OPEN',
    severity varchar(32) not null default 'warning',
    closed_at timestamp,
    detail_json jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_mac_events_type_time on nms_mac_events(event_type, event_time desc);
create index idx_nms_mac_events_mac on nms_mac_events(mac_address);

create table nms_vct_jobs (
    id bigserial primary key,
    job_no varchar(128) not null unique,
    switch_id bigint references nms_switches(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    trigger_type varchar(64) not null,
    trigger_alert_id bigint references alerts(id) on delete set null,
    trigger_work_order_id bigint,
    requested_by varchar(128),
    status varchar(32) not null default 'PENDING',
    error_message varchar(2000),
    requested_at timestamp not null default now(),
    finished_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_vct_jobs_switch_port_time on nms_vct_jobs(switch_port_id, requested_at desc);
create index idx_nms_vct_jobs_status on nms_vct_jobs(status);

create table nms_vct_test_records (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    switch_id bigint references nms_switches(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    job_id bigint references nms_vct_jobs(id) on delete set null,
    trigger_type varchar(64) not null default 'MANUAL',
    trigger_alert_id bigint references alerts(id) on delete set null,
    trigger_work_order_id bigint,
    pair_status_json jsonb not null default '{}'::jsonb,
    cable_length_m numeric(10,2),
    fault_distance_m numeric(10,2),
    raw_result jsonb not null default '{}'::jsonb,
    result_status varchar(64) not null default 'UNKNOWN',
    test_status varchar(64) not null default 'UNKNOWN',
    error_message varchar(2000),
    tested_by varchar(128),
    test_time timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_vct_switch_port_time on nms_vct_test_records(switch_port_id, test_time desc);

create table nms_operation_logs (
    id bigserial primary key,
    operator_name varchar(128),
    action varchar(128) not null,
    target_type varchar(64),
    target_id varchar(128),
    request_payload jsonb,
    result_status varchar(32) not null default 'SUCCESS',
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_operation_logs_action_time on nms_operation_logs(action, created_at desc);

create table nms_system_configs (
    id bigserial primary key,
    config_key varchar(128) not null unique,
    config_value varchar(2000),
    config_json jsonb,
    value_type varchar(32) not null default 'TEXT',
    encrypted boolean not null default false,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table nms_alarm_actions (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    action varchar(64) not null,
    operator_name varchar(128),
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_alarm_actions_alert on nms_alarm_actions(alert_id, created_at desc);

create table nms_alarm_push_records (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    push_channel varchar(64) not null default 'WEBSOCKET',
    target varchar(255),
    payload jsonb,
    status varchar(32) not null default 'PENDING',
    error_message varchar(1000),
    pushed_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_alarm_push_alert on nms_alarm_push_records(alert_id, created_at desc);

create table nms_service_health (
    id bigserial primary key,
    component varchar(64) not null unique,
    display_name varchar(128) not null,
    enabled boolean not null default true,
    status varchar(32) not null default 'UNKNOWN',
    last_success_at timestamp,
    last_failure_at timestamp,
    success_count bigint not null default 0,
    failure_count bigint not null default 0,
    last_error varchar(2000),
    detail_json jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table nms_scheduler_runs (
    id bigserial primary key,
    job_name varchar(128) not null,
    status varchar(32) not null,
    started_at timestamp not null default now(),
    finished_at timestamp,
    duration_ms bigint,
    result_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_scheduler_runs_job_time on nms_scheduler_runs(job_name, started_at desc);

create table nms_mac_policies (
    id bigserial primary key,
    relation_id bigint references nms_port_relations(id) on delete cascade,
    switch_port_id bigint references nms_switch_ports(id) on delete cascade,
    policy_name varchar(128) not null,
    port_role varchar(64) not null default 'NORMAL_TERMINAL',
    mac_policy varchar(64) not null default 'STRICT_SINGLE',
    mac_limit integer not null default 1,
    lost_grace_seconds integer not null default 180,
    flapping_window_seconds integer not null default 300,
    flapping_threshold integer not null default 5,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_nms_mac_policies_limit check (mac_limit >= 1)
);
create index idx_nms_mac_policies_relation on nms_mac_policies(relation_id);
create index idx_nms_mac_policies_switch_port on nms_mac_policies(switch_port_id);

create table nms_mac_policy_lists (
    id bigserial primary key,
    policy_id bigint not null references nms_mac_policies(id) on delete cascade,
    list_type varchar(32) not null,
    mac_address varchar(64) not null,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(policy_id, list_type, mac_address)
);
create index idx_nms_mac_policy_lists_mac on nms_mac_policy_lists(mac_address);

create table nms_mac_analysis_runs (
    id bigserial primary key,
    started_at timestamp not null default now(),
    finished_at timestamp,
    snapshot_since timestamp,
    snapshots_scanned integer not null default 0,
    events_created integer not null default 0,
    alerts_created integer not null default 0,
    status varchar(32) not null default 'SUCCESS',
    error_message varchar(2000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_mac_analysis_runs_started on nms_mac_analysis_runs(started_at desc);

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

create table planned_port_links (
    id bigserial primary key,
    rack_id bigint not null references racks(id) on delete cascade,
    port_a_id bigint not null references ports(id) on delete cascade,
    port_b_id bigint not null references ports(id) on delete cascade,
    info_point_id bigint references info_points(id) on delete set null,
    static_link_id bigint references static_links(id) on delete set null,
    source varchar(16) not null default 'MANUAL',
    link_label varchar(128),
    status varchar(32) not null default 'ACTIVE',
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_planned_port_link_distinct_ports check (port_a_id <> port_b_id),
    constraint ck_planned_port_links_source check (source in ('MANUAL', 'STATIC')),
    constraint ck_planned_port_links_active_info_point check (status <> 'ACTIVE' or info_point_id is not null)
);
create index idx_planned_port_links_rack on planned_port_links(rack_id);
create index idx_planned_port_links_port_a on planned_port_links(port_a_id);
create index idx_planned_port_links_port_b on planned_port_links(port_b_id);
create index idx_planned_port_links_info_point on planned_port_links(info_point_id);
create unique index uk_planned_port_links_active_info_point on planned_port_links(info_point_id)
    where status = 'ACTIVE' and info_point_id is not null;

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
returns trigger language plpgsql as $$
begin
    if new.status = 'ACTIVE' and exists (
        select 1 from planned_port_links existing
        where existing.status = 'ACTIVE' and existing.id <> coalesce(new.id, -1)
          and (existing.port_a_id in (new.port_a_id, new.port_b_id) or existing.port_b_id in (new.port_a_id, new.port_b_id))
    ) then
        raise exception 'planned link endpoint is already occupied' using errcode = '23505';
    end if;
    return new;
end;
$$;
create trigger trg_planned_port_endpoint_unique before insert or update of port_a_id, port_b_id, status on planned_port_links
for each row execute function enforce_active_planned_port_endpoint();

create or replace function enforce_active_actual_port_endpoint()
returns trigger language plpgsql as $$
begin
    if new.status = 'CONNECTED' and exists (
        select 1 from actual_port_links existing
        where existing.status = 'CONNECTED' and existing.id <> coalesce(new.id, -1)
          and (existing.port_a_id in (new.port_a_id, new.port_b_id) or existing.port_b_id in (new.port_a_id, new.port_b_id))
    ) then
        raise exception 'actual link endpoint is already occupied' using errcode = '23505';
    end if;
    return new;
end;
$$;
create trigger trg_actual_port_endpoint_unique before insert or update of port_a_id, port_b_id, status on actual_port_links
for each row execute function enforce_active_actual_port_endpoint();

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
create index idx_dynamic_link_events_endpoint_time on dynamic_link_events(source_type, source_id, target_type, target_id, event_time desc);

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
create index idx_dynamic_links_endpoint on dynamic_links(source_type, source_id, target_type, target_id);
create index idx_dynamic_links_status on dynamic_links(status);

create table link_comparisons (
    id bigserial primary key,
    static_link_id bigint references static_links(id) on delete set null,
    dynamic_link_id bigint references dynamic_links(id) on delete set null,
    result_type varchar(64) not null,
    message varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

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
    ip_address varchar(64), mac_address varchar(64), hostname varchar(128),
    device_name varchar(128), port_name varchar(128), vlan varchar(64), source varchar(64),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table report_snapshots (
    id bigserial primary key,
    report_type varchar(64) not null, title varchar(128) not null, payload text,
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table screen_configs (
    id bigserial primary key,
    config_key varchar(128) not null unique, title varchar(128) not null,
    layout_json text, theme varchar(64) not null default 'dark',
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table room_layouts (
    id bigserial primary key,
    room_id bigint references rooms(id) on delete cascade,
    layout_name varchar(128) not null,
    width numeric(10,2) not null default 12, depth numeric(10,2) not null default 8,
    height numeric(10,2) not null default 3, camera_json text,
    created_at timestamp not null default now(), updated_at timestamp not null default now(), unique(room_id)
);

create table rack_layouts (
    id bigserial primary key,
    room_layout_id bigint references room_layouts(id) on delete cascade,
    rack_id bigint references racks(id) on delete cascade,
    x numeric(10,2) not null default 0, y numeric(10,2) not null default 0, z numeric(10,2) not null default 0,
    rotation_y numeric(10,2) not null default 0,
    width numeric(10,2) not null default 0.8, depth numeric(10,2) not null default 1.1,
    height numeric(10,2) not null default 2.1, visual_status varchar(32),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_rack_layouts_room_layout_id on rack_layouts(room_layout_id);

create table campuses (
    id bigserial primary key,
    code varchar(64) not null unique, name varchar(128) not null,
    map_provider varchar(64) not null default 'leaflet',
    center_lat numeric(12,8) not null default 31.23040000,
    center_lng numeric(12,8) not null default 121.47370000,
    zoom integer not null default 17, remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table building_geo (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    building_id bigint references buildings(id) on delete cascade,
    lat numeric(12,8) not null, lng numeric(12,8) not null, geometry_json text,
    created_at timestamp not null default now(), updated_at timestamp not null default now(), unique(building_id)
);

create table ducts (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    code varchar(64) not null, name varchar(128) not null,
    lat numeric(12,8) not null, lng numeric(12,8) not null,
    duct_type varchar(64), status varchar(32) not null default 'ACTIVE', remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table cable_paths (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    code varchar(64) not null, name varchar(128) not null, path_json text not null,
    path_type varchar(64) not null default 'OPTICAL', status varchar(32) not null default 'ACTIVE', remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table optical_cables (
    id bigserial primary key,
    code varchar(64) not null unique, name varchar(128) not null,
    start_building_id bigint references buildings(id) on delete set null,
    end_building_id bigint references buildings(id) on delete set null,
    cable_path_id bigint references cable_paths(id) on delete set null,
    capacity integer not null default 12, used_cores integer not null default 0,
    status varchar(32) not null default 'ACTIVE', remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table fiber_cores (
    id bigserial primary key,
    optical_cable_id bigint references optical_cables(id) on delete cascade,
    core_no integer not null, status varchar(32) not null default 'FREE', remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now(), unique(optical_cable_id, core_no)
);

create table fiber_core_bindings (
    id bigserial primary key,
    fiber_core_id bigint references fiber_cores(id) on delete cascade,
    static_link_id bigint references static_links(id) on delete set null,
    link_code varchar(128), business_name varchar(128),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table gis_layers (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    floor_id bigint references floors(id) on delete cascade,
    layer_code varchar(128) not null, layer_name varchar(128) not null,
    layer_type varchar(64) not null default 'CUSTOM', geometry_type varchar(64) not null default 'MIXED',
    source_type varchar(64) not null default 'MANUAL', visible boolean not null default true,
    editable boolean not null default true, z_index integer not null default 100, style_json text,
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_gis_layers_campus_id on gis_layers(campus_id);
create index idx_gis_layers_floor_id on gis_layers(floor_id);
create unique index uk_gis_layers_campus_code on gis_layers(campus_id, layer_code) where campus_id is not null;
create unique index uk_gis_layers_floor_code on gis_layers(floor_id, layer_code) where floor_id is not null;

create table gis_features (
    id bigserial primary key,
    layer_id bigint not null references gis_layers(id) on delete cascade,
    feature_code varchar(128), feature_name varchar(128), feature_type varchar(64), geometry_json text not null,
    properties_json text, source_entity_id bigint, source_entity_type varchar(64),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_gis_features_layer_id on gis_features(layer_id);
create index idx_gis_features_source on gis_features(source_entity_type, source_entity_id);

create table cad_import_jobs (
    id bigserial primary key,
    job_no varchar(64) not null unique, file_name varchar(255) not null, file_type varchar(32) not null,
    storage_url varchar(512) not null, status varchar(32) not null default 'UPLOADED',
    target_type varchar(32) not null, target_id bigint not null, selected_layers_json text, calibration_json text,
    result_summary_json text, error_message text, operator_name varchar(128),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_cad_import_jobs_status on cad_import_jobs(status);
create index idx_cad_import_jobs_target on cad_import_jobs(target_type, target_id);

create table cad_import_layers (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    cad_layer_name varchar(255) not null, entity_count integer not null default 0,
    entity_types_json text, bounds_json text, selected boolean not null default false,
    target_gis_layer_id bigint references gis_layers(id) on delete set null,
    created_at timestamp not null default now(), updated_at timestamp not null default now(), unique(job_id, cad_layer_name)
);
create index idx_cad_import_layers_job on cad_import_layers(job_id);

create table cad_import_failures (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    cad_layer_name varchar(255), entity_handle varchar(128), entity_type varchar(64), error_message text not null,
    raw_payload text, created_at timestamp not null default now()
);
create index idx_cad_import_failures_job on cad_import_failures(job_id);

create table work_orders (
    id bigserial primary key,
    order_no varchar(128) not null unique, title varchar(255) not null,
    source_type varchar(64), source_id bigint, alert_id bigint references alerts(id) on delete set null,
    priority varchar(32) not null default 'medium', assignee varchar(128), status varchar(32) not null default 'open',
    sla_due_at timestamp, close_result varchar(1000),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_work_orders_status on work_orders(status);
create index idx_work_orders_status_priority on work_orders(status, priority);

create table work_order_logs (
    id bigserial primary key,
    work_order_id bigint references work_orders(id) on delete cascade,
    action varchar(64) not null, operator_name varchar(128), message varchar(1000),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table inspection_tasks (
    id bigserial primary key,
    task_no varchar(128) not null unique, name varchar(128) not null,
    target_type varchar(64), target_id bigint, assignee varchar(128), schedule_rule varchar(128),
    status varchar(32) not null default 'active',
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table inspection_records (
    id bigserial primary key,
    task_id bigint references inspection_tasks(id) on delete set null,
    qr_code varchar(128), target_type varchar(64), target_id bigint, result varchar(32) not null default 'normal',
    inspector varchar(128), notes varchar(1000), checked_at timestamp not null default now(),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_inspection_records_target on inspection_records(target_type, target_id);

create table inspection_exceptions (
    id bigserial primary key,
    record_id bigint references inspection_records(id) on delete cascade,
    title varchar(255) not null, severity varchar(32) not null default 'warning', status varchar(32) not null default 'open',
    work_order_id bigint references work_orders(id) on delete set null,
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table analysis_snapshots (
    id bigserial primary key,
    metric_type varchar(64) not null, metric_key varchar(128) not null,
    metric_value numeric(18,4) not null default 0, bucket_time timestamp not null default now(), payload text,
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_analysis_snapshots_metric on analysis_snapshots(metric_type, bucket_time);

create table capacity_suggestions (
    id bigserial primary key,
    suggestion_type varchar(64) not null, title varchar(255) not null, content varchar(1000),
    severity varchar(32) not null default 'medium', status varchar(32) not null default 'open',
    source_type varchar(64), source_id bigint, created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table webhook_configs (
    id bigserial primary key,
    name varchar(128) not null, endpoint_url varchar(500) not null, secret varchar(255), enabled boolean not null default true,
    event_types varchar(500), retry_policy varchar(128) not null default '3x',
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table webhook_deliveries (
    id bigserial primary key,
    webhook_id bigint references webhook_configs(id) on delete cascade,
    event_type varchar(64) not null, payload text, response_code integer, response_body varchar(1000),
    retry_count integer not null default 0, status varchar(32) not null default 'pending',
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);
create index idx_webhook_deliveries_status on webhook_deliveries(status, event_type);

create table integration_configs (
    id bigserial primary key,
    integration_type varchar(64) not null, name varchar(128) not null, endpoint_url varchar(500),
    auth_config text, enabled boolean not null default false, remark varchar(500),
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table notification_configs (
    id bigserial primary key,
    config_key varchar(128) not null unique, smtp_host varchar(255), smtp_port integer not null default 25,
    smtp_username varchar(255), smtp_password varchar(255), from_address varchar(255), enabled boolean not null default false,
    remark varchar(500), created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table notification_events (
    id bigserial primary key,
    event_type varchar(64) not null, target_user_id bigint references app_user(id) on delete set null,
    target_email varchar(255), title varchar(255) not null, content varchar(2000), status varchar(32) not null default 'pending',
    error_message varchar(1000), created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create table help_documents (
    id bigserial primary key,
    doc_key varchar(128) not null unique, title varchar(255) not null, content text, sort_order integer not null default 0,
    created_at timestamp not null default now(), updated_at timestamp not null default now()
);

create or replace function validate_rack_wiring_room()
returns trigger language plpgsql as $$
begin
    if new.room_id is null or not exists (select 1 from rooms where id = new.room_id and wiring_room = true) then
        raise exception '机柜只能归属于配线间';
    end if;
    return new;
end;
$$;
create trigger trg_validate_rack_wiring_room before insert or update of room_id on racks
for each row execute function validate_rack_wiring_room();

create or replace view nms_relation_status_view as
select r.id, r.relation_code, c.customer_code, ip.code as info_point_code, ip.name as info_point_name,
       pp.panel_code, pp.panel_name, ppp.port_no as patch_port_no, ppp.physical_status, ppp.compliance_status,
       ppp.actual_jumper_uid, ppp.expected_jumper_uid as panel_expected_jumper_uid,
       sw.switch_code, sw.switch_name, sp.if_name, sp.oper_status, sp.admin_status, sp.last_mac,
       r.expected_jumper_uid, r.port_role, r.mac_policy, r.mac_limit,
       case
           when r.patch_panel_port_id is null or r.switch_port_id is null then 'UNBOUND'
           when coalesce(ppp.alarm_active, false) and ppp.active_alarm_type is not null then ppp.active_alarm_type
           when ppp.compliance_status in ('ILLEGAL_CONNECT', 'ILLEGAL_DISCONNECT', 'CONFLICT') then ppp.compliance_status
           when sp.admin_status = 'DOWN' then 'SWITCH_ADMIN_DOWN'
           when sp.oper_status = 'DOWN' then 'SWITCH_LINK_DOWN'
           when r.expected_jumper_uid is not null and ppp.actual_jumper_uid is not null and r.expected_jumper_uid <> ppp.actual_jumper_uid then 'PANEL_ILLEGAL_CONNECT'
           when r.expected_jumper_uid is not null and (ppp.actual_jumper_uid is null or ppp.actual_jumper_uid = '') then 'PANEL_DISCONNECTED'
           when ppp.physical_status in ('CONNECTED', 'NORMAL', 'ONLINE') and sp.oper_status in ('UP', 'UNKNOWN') then 'NORMAL'
           else coalesce(r.relation_status, 'UNKNOWN')
       end as computed_status,
       greatest(coalesce(r.updated_at, timestamp '1970-01-01'), coalesce(ppp.updated_at, timestamp '1970-01-01'), coalesce(sp.updated_at, timestamp '1970-01-01')) as updated_at
from nms_port_relations r
left join nms_customers c on c.id = r.customer_id
left join info_points ip on ip.id = r.info_point_id
left join nms_patch_panels pp on pp.id = r.patch_panel_id
left join nms_patch_panel_ports ppp on ppp.id = r.patch_panel_port_id
left join nms_switches sw on sw.id = r.switch_id
left join nms_switch_ports sp on sp.id = r.switch_port_id;

create table nms_role_permissions (
    id bigserial primary key,
    role varchar(32) not null,
    permission varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(role, permission)
);

create table nms_user_modes (
    id bigserial primary key,
    user_id bigint references app_user(id) on delete cascade,
    mode varchar(32) not null default 'COMMAND',
    updated_at timestamp not null default now(),
    unique(user_id)
);

-- 仅写入系统运行所需的参考数据，不创建客户、楼宇、机柜、DTU、信息点或链路等业务资产。
insert into notification_configs(config_key, enabled, remark)
values ('default-mail', false, '填写 SMTP 信息后可启用告警邮件推送');

insert into nms_role_permissions(role, permission)
values
    ('ADMIN', '*'),
    ('OPERATOR', 'alerts:write'),
    ('OPERATOR', 'commands:write'),
    ('OPERATOR', 'snmp:write'),
    ('OPERATOR', 'mac:write'),
    ('OPERATOR', 'vct:write'),
    ('VIEWER', 'read:*');

insert into device_brands(code, name, remark)
values ('SYSTEM_DEFAULT', '系统默认', '系统内置默认设备模板品牌');

insert into device_models(
    brand_id, model_code, device_category, panel_image_url, panel_layout,
    port_count, u_height, system_default, standard_width, standard_height, remark
)
select brand.id, template.model_code, template.device_category, template.panel_image_url, template.panel_layout,
       template.port_count, 1, true, 2172, 724, template.remark
from device_brands brand
cross join (
    values
        ('ws-0', 'DTU', '/device-panels/dtu.png', 'DTU_RACK_1U', 4, '系统默认 DTU 模板'),
        ('panel-x', 'ELECTRONIC_PATCH_PANEL', '/device-panels/panel.png', 'ELECTRONIC_PATCH_24', 24, '系统默认电子配线架模板'),
        ('switch-s', 'SWITCH', '/device-panels/switch.png', 'SWITCH_24_4', 28, '系统默认交换机模板')
) as template(model_code, device_category, panel_image_url, panel_layout, port_count, remark)
where brand.code = 'SYSTEM_DEFAULT';

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role
)
select model.id, port.port_name, port.port_type, port.port_order, port.row_no, port.col_no,
       port.x_percent, port.y_percent, port.width_percent, port.height_percent,
       port.indicator_x_percent, port.indicator_y_percent, port.indicator_size_percent, 'PORT'
from device_models model
join (
    values
        ('ETH0', 'RJ45', 1, 1, 1, 26.7000, 61.0000, 4.4000, 16.0000, 26.1000, 52.5000, 1.2000),
        ('ETH1', 'RJ45', 2, 1, 2, 31.0000, 61.0000, 4.4000, 16.0000, 31.7000, 52.5000, 1.2000),
        ('CONSOLE', 'RJ45', 3, 1, 3, 37.1000, 61.0000, 4.4000, 16.0000, 38.0000, 52.5000, 1.2000),
        ('USB', 'USB', 4, 1, 4, 43.0000, 60.4000, 2.5000, 16.5000, null, null, null)
) as port(port_name, port_type, port_order, row_no, col_no, x_percent, y_percent, width_percent, height_percent, indicator_x_percent, indicator_y_percent, indicator_size_percent)
  on model.model_code = 'ws-0';

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role
)
select model.id,
       'GE' || series.port_order,
       'RJ45',
       series.port_order,
       case when series.port_order <= 12 then 1 else 2 end,
       case when series.port_order <= 12 then series.port_order else series.port_order - 12 end,
       round((21.7 + ((case when series.port_order <= 12 then series.port_order else series.port_order - 12 end) - 1) * 5.03)::numeric, 4),
       case when series.port_order <= 12 then 47.6000 else 62.4000 end,
       3.8000, 10.4000,
       round((21.7 + ((case when series.port_order <= 12 then series.port_order else series.port_order - 12 end) - 1) * 5.03)::numeric, 4),
       case when series.port_order <= 12 then 41.7000 else 56.5000 end,
       1.3000, 'PORT'
from device_models model
cross join generate_series(1, 24) as series(port_order)
where model.model_code = 'switch-s';

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role
)
select model.id,
       'SFP' || series.port_order,
       'SFP+',
       series.port_order + 24,
       case when series.port_order <= 2 then 1 else 2 end,
       series.port_order + 12,
       case series.port_order when 1 then 77.0000 when 2 then 82.6000 when 3 then 77.0000 else 82.6000 end,
       case when series.port_order <= 2 then 47.6000 else 63.0000 end,
       4.2000, 13.0000,
       case series.port_order when 1 then 77.0000 when 2 then 82.6000 when 3 then 77.0000 else 82.6000 end,
       case when series.port_order <= 2 then 40.6000 else 56.0000 end,
       1.3000, 'PORT'
from device_models model
cross join generate_series(1, 4) as series(port_order)
where model.model_code = 'switch-s';

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role
)
select model.id,
       'P' || series.port_order,
       'RJ45',
       series.port_order,
       1,
       series.port_order,
       round((15.2 + (series.port_order - 1) * 3.74)::numeric, 4),
       55.3000, 2.9500, 11.2000,
       round((15.2 + (series.port_order - 1) * 3.74)::numeric, 4),
       43.6000, 1.3500, 'PORT'
from device_models model
cross join generate_series(1, 24) as series(port_order)
where model.model_code = 'panel-x';

-- Folded from V2__dtu_panel_model_policy.sql; retained in execution order to preserve the confirmed final behavior.
alter table dtu_controllers
    add column if not exists default_panel_model_id bigint references device_models(id) on delete set null;

create index if not exists idx_dtu_controllers_default_panel_model
    on dtu_controllers(default_panel_model_id)
    where default_panel_model_id is not null;

-- Folded from V3__mqtt_status_command_tracking.sql; retained in execution order to preserve the confirmed final behavior.
create table command_status_expectations (
    id bigserial primary key,
    command_id bigint not null references commands(id) on delete cascade,
    response_kind varchar(64) not null,
    panel_id varchar(128),
    mqtt_msg_id varchar(128),
    fulfilled_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create unique index uk_command_status_expectation_scope
    on command_status_expectations(command_id, response_kind, coalesce(panel_id, ''));
create index idx_command_status_expectations_waiting
    on command_status_expectations(response_kind, panel_id)
    where fulfilled_at is null;

-- Folded from V4__manual_planned_link_optional_info_point.sql; retained in execution order to preserve the confirmed final behavior.
alter table planned_port_links
    drop constraint if exists ck_planned_port_links_active_info_point;

alter table planned_port_links
    add constraint ck_planned_port_links_active_info_point
    check (status <> 'ACTIVE' or source = 'MANUAL' or info_point_id is not null);

alter table planned_port_links
    add column if not exists version bigint not null default 0;

-- Folded from V5__planned_link_combined_verification.sql; retained in execution order to preserve the confirmed final behavior.
-- Planned rack links are expected switch-port <-> patch-panel-port connections.
-- Patch-panel RFID and switch SNMP are independent evidence sources; neither
-- source is allowed to manufacture a precise "actual link".

alter table nms_switches
    add column device_id bigint references devices(id) on delete cascade;

create unique index uk_nms_switches_device_id
    on nms_switches(device_id)
    where device_id is not null;

alter table nms_switch_ports
    add column device_port_id bigint references ports(id) on delete set null,
    add column binding_method varchar(32);

create unique index uk_nms_switch_ports_device_port_id
    on nms_switch_ports(device_port_id)
    where device_port_id is not null;

create table planned_link_verifications (
    planned_link_id bigint primary key references planned_port_links(id) on delete cascade,
    rack_id bigint not null references racks(id) on delete cascade,
    state varchar(16) not null default 'PENDING',
    reason_code varchar(64) not null default 'AWAITING_EVIDENCE',
    verification_level varchar(32) not null default 'NONE',
    panel_status varchar(32),
    panel_jumper_uid varchar(32),
    panel_online boolean,
    panel_observed_at timestamp,
    switch_admin_status varchar(32),
    switch_oper_status varchar(32),
    switch_speed_mbps bigint,
    switch_mac_count integer,
    switch_observed_at timestamp,
    trigger_source varchar(32) not null default 'PLAN_CHANGED',
    requested_at timestamp not null default now(),
    verified_at timestamp,
    attempt_count integer not null default 0,
    last_error varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_planned_link_verification_state
        check (state in ('PENDING', 'CORRECT', 'ERROR', 'UNKNOWN')),
    constraint ck_planned_link_verification_level
        check (verification_level in ('NONE', 'PANEL_ONLY', 'SWITCH_ONLY', 'DUAL_SIGNAL'))
);

create index idx_planned_link_verifications_rack_state
    on planned_link_verifications(rack_id, state);

comment on table actual_port_links is
    'Deprecated: switch ports have no RFID identity. Runtime link verification uses planned_link_verifications and never infers precise actual endpoint pairs.';

-- Folded from V6__device_model_configuration_lifecycle.sql; retained in execution order to preserve the confirmed final behavior.
alter table device_models
    add column configuration_status varchar(16) not null default 'DRAFT',
    add column version integer not null default 0,
    add column configured_at timestamp;

alter table device_models
    add constraint ck_device_models_configuration_status
        check (configuration_status in ('DRAFT', 'READY')),
    add constraint ck_device_models_version_non_negative
        check (version >= 0);

update device_models model
set configuration_status = case
        when nullif(btrim(model.panel_image_url), '') is not null
             and model.port_count > 0
             and (
                 select count(*)
                 from device_model_ports model_port
                 where model_port.model_id = model.id
                   and model_port.visual_role = 'PORT'
             ) = model.port_count
            then 'READY'
        else 'DRAFT'
    end,
    configured_at = case
        when nullif(btrim(model.panel_image_url), '') is not null
             and model.port_count > 0
             and (
                 select count(*)
                 from device_model_ports model_port
                 where model_port.model_id = model.id
                   and model_port.visual_role = 'PORT'
             ) = model.port_count
            then now()
        else null
    end;

create index idx_device_models_configuration_status
    on device_models(configuration_status, device_category, brand_id);

comment on column device_models.configuration_status is
    'DRAFT models remain editable in model management; only READY models may be assigned to device assets.';
comment on column device_models.version is
    'Optimistic-lock version for atomic model metadata and model-port configuration saves.';

-- Folded from V7__mqtt_port_state_and_mapping_delivery.sql; retained in execution order to preserve the confirmed final behavior.
-- Adds the P0 state clocks and mapping delivery trace to the earlier baseline
-- definitions above; the statements stay ordered to preserve the final state.
alter table dtu_port_states
    add column if not exists physical_payload_timestamp bigint,
    add column if not exists compliance_payload_timestamp bigint,
    add column if not exists alarm_payload_timestamp bigint;

alter table nms_patch_panel_ports
    add column if not exists physical_payload_timestamp bigint,
    add column if not exists compliance_payload_timestamp bigint,
    add column if not exists alarm_payload_timestamp bigint,
    add column if not exists mapping_version bigint not null default 0,
    add column if not exists pending_expected_jumper_uid varchar(128),
    add column if not exists pending_mapping_version bigint,
    add column if not exists applied_expected_jumper_uid varchar(128),
    add column if not exists applied_mapping_version bigint,
    add column if not exists mapping_sync_status varchar(32) not null default 'PENDING',
    add column if not exists mapping_last_published_at timestamp,
    add column if not exists mapping_applied_at timestamp,
    add column if not exists mapping_last_error_code integer,
    add column if not exists mapping_last_error_message varchar(1000);

create table if not exists nms_mapping_sync_targets (
    id bigserial primary key,
    command_id bigint not null references commands(id) on delete cascade,
    patch_panel_port_id bigint not null references nms_patch_panel_ports(id) on delete cascade,
    expected_jumper_uid varchar(128),
    mapping_version bigint not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(command_id, patch_panel_port_id)
);

create index if not exists idx_nms_mapping_sync_targets_command on nms_mapping_sync_targets(command_id);
create index if not exists idx_nms_panel_ports_mapping_state on nms_patch_panel_ports(mapping_sync_status, pending_mapping_version);

create or replace function sync_nms_relation_expected_mapping()
returns trigger
language plpgsql
as $$
begin
    if new.patch_panel_port_id is not null
       and (tg_op = 'INSERT' or new.expected_jumper_uid is distinct from old.expected_jumper_uid
            or new.patch_panel_port_id is distinct from old.patch_panel_port_id) then
        update nms_patch_panel_ports
        set expected_jumper_uid = new.expected_jumper_uid,
            pending_expected_jumper_uid = new.expected_jumper_uid,
            mapping_version = mapping_version + 1,
            pending_mapping_version = mapping_version + 1,
            mapping_sync_status = 'PENDING',
            mapping_last_published_at = null,
            mapping_last_error_code = null,
            mapping_last_error_message = null,
            updated_at = now()
        where id = new.patch_panel_port_id;
    end if;
    return new;
end;
$$;

drop trigger if exists trg_sync_nms_relation_expected_mapping on nms_port_relations;
create trigger trg_sync_nms_relation_expected_mapping
after insert or update of expected_jumper_uid, patch_panel_port_id on nms_port_relations
for each row execute function sync_nms_relation_expected_mapping();

-- Folded from V8__p2_menu_cleanup_and_snmp_mac_scan.sql; retained in execution order to preserve the confirmed final behavior.
-- P2 navigation cleanup removes disconnected demo/history modules. The rack
-- planning tables, floor maps and real RFID + SNMP verification data remain.

delete from scan_results;
delete from scan_jobs;

alter table scan_jobs
    add column start_ip varchar(64),
    add column end_ip varchar(64),
    add column operator_name varchar(128),
    add column error_message varchar(1000);

alter table scan_results
    add column switch_id bigint references nms_switches(id) on delete cascade,
    add column switch_port_id bigint references nms_switch_ports(id) on delete set null,
    add column if_index integer,
    add column snmp_version varchar(16),
    add column snapshot_time timestamp not null default now();

alter table scan_results
    alter column job_id set not null,
    alter column switch_id set not null;

alter table nms_mac_snapshots
    add column scan_job_id bigint references scan_jobs(id) on delete set null;

create index idx_scan_jobs_created_at on scan_jobs(created_at desc);
create index idx_scan_results_job on scan_results(job_id, id);
create index idx_nms_mac_snapshots_scan_job on nms_mac_snapshots(scan_job_id)
    where scan_job_id is not null;
create unique index uk_scan_results_job_mac_port
    on scan_results(job_id, switch_id, if_index, mac_address, coalesce(vlan, ''));

drop table if exists webhook_deliveries;
drop table if exists webhook_configs;
drop table if exists integration_configs;
drop table if exists capacity_suggestions;
drop table if exists analysis_snapshots;
drop table if exists inspection_exceptions;
drop table if exists inspection_records;
drop table if exists inspection_tasks;
drop table if exists cad_import_failures;
drop table if exists cad_import_layers;
drop table if exists cad_import_jobs;
drop table if exists gis_features;
drop table if exists gis_layers;
drop table if exists fiber_core_bindings;
drop table if exists fiber_cores;
drop table if exists optical_cables;
drop table if exists cable_paths;
drop table if exists ducts;
drop table if exists building_geo;
drop table if exists campuses;
drop table if exists rack_layouts;
drop table if exists room_layouts;
drop table if exists link_comparisons;
drop table if exists dynamic_links;
drop table if exists dynamic_link_events;
drop table if exists links;

-- Folded from V9__mqtt_command_and_broadcast_lifecycle.sql; retained in execution order to preserve the confirmed final behavior.
-- Command lifecycle and one-to-many CONFIG broadcast response tracking.
alter table commands
    add column if not exists deadline_at timestamp,
    add column if not exists accepted_at timestamp,
    add column if not exists response_stage varchar(32),
    add column if not exists last_response_at timestamp;

create index if not exists idx_commands_deadline_status
    on commands(status, deadline_at)
    where status in ('pending', 'running', 'awaiting_restart_confirmation');

create table if not exists mqtt_broadcast_operations (
    id bigserial primary key,
    message_id varchar(128) not null unique,
    operation_type varchar(64) not null,
    customer_id varchar(128) not null default '',
    config_version varchar(128),
    payload jsonb not null,
    status varchar(32) not null default 'PUBLISHING',
    expected_count integer not null default 0,
    response_count integer not null default 0,
    published_at timestamp,
    expires_at timestamp not null,
    completed_at timestamp,
    error_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_mqtt_broadcast_operations_status
    on mqtt_broadcast_operations(status, expires_at);

create table if not exists mqtt_broadcast_responses (
    id bigserial primary key,
    operation_id bigint not null references mqtt_broadcast_operations(id) on delete cascade,
    customer_id varchar(128) not null,
    dtu_code varchar(128) not null,
    response_msg_id varchar(128) not null,
    success boolean not null,
    error_code integer,
    error_message varchar(1000),
    result jsonb,
    received_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(operation_id, customer_id, dtu_code)
);
create index if not exists idx_mqtt_broadcast_responses_operation
    on mqtt_broadcast_responses(operation_id, received_at);

-- Folded from V10__vct_cli_ssh_execution.sql; retained in execution order to preserve the confirmed final behavior.
create table nms_switch_cli_configs (
    switch_id bigint primary key references nms_switches(id) on delete cascade,
    vendor_profile varchar(32) not null,
    ssh_port integer not null default 22,
    username varchar(128) not null,
    encrypted_password text not null,
    host_key_fingerprint varchar(255) not null,
    connect_timeout_seconds integer not null default 10,
    command_timeout_seconds integer not null default 45,
    enabled boolean not null default true,
    last_test_status varchar(32) not null default 'NOT_TESTED',
    last_test_message varchar(1000),
    last_tested_at timestamp,
    created_by varchar(128),
    updated_by varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_nms_switch_cli_vendor_profile check (vendor_profile in ('HUAWEI_VRP', 'H3C_COMWARE', 'CISCO_IOS')),
    constraint ck_nms_switch_cli_ssh_port check (ssh_port between 1 and 65535),
    constraint ck_nms_switch_cli_connect_timeout check (connect_timeout_seconds between 3 and 60),
    constraint ck_nms_switch_cli_command_timeout check (command_timeout_seconds between 10 and 180),
    constraint ck_nms_switch_cli_username_not_blank check (btrim(username) <> ''),
    constraint ck_nms_switch_cli_password_not_blank check (btrim(encrypted_password) <> ''),
    constraint ck_nms_switch_cli_fingerprint_not_blank check (btrim(host_key_fingerprint) <> '')
);

alter table nms_vct_jobs
    add column execution_mode varchar(32) not null default 'SSH_CLI',
    add column command_profile varchar(32),
    add column started_at timestamp,
    add column result_json jsonb not null default '{}'::jsonb,
    add column message varchar(1000);

create unique index uk_nms_vct_jobs_active_switch
    on nms_vct_jobs(switch_id)
    where status in ('PENDING', 'RUNNING');

create index idx_nms_vct_jobs_requested_at on nms_vct_jobs(requested_at desc);

-- Folded from V11__alert_evidence_rules_and_timeline.sql; retained in execution order to preserve the confirmed final behavior.
-- Immutable platform evidence and cross-domain operational timeline.
create table nms_patch_panel_event_facts (
    id bigserial primary key,
    customer_id varchar(128) not null,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    dtu_code varchar(128) not null,
    panel_id varchar(128) not null,
    port_no integer not null,
    mqtt_msg_id varchar(128) not null,
    event_id varchar(128),
    fact_type varchar(32) not null,
    event_type varchar(64),
    alarm_type varchar(64),
    severity varchar(32),
    expected_jumper_uid varchar(128),
    actual_jumper_uid varchar(128),
    previous_jumper_uid varchar(128),
    payload_timestamp bigint,
    evidence_json jsonb not null default '{}'::jsonb,
    received_at timestamp not null default now(),
    created_at timestamp not null default now(),
    constraint ck_nms_patch_panel_event_fact_type check (fact_type in ('EVENT', 'ALARM', 'STATUS')),
    unique(mqtt_msg_id, panel_id, port_no, fact_type)
);
create unique index uk_nms_patch_panel_event_facts_business_event
    on nms_patch_panel_event_facts(customer_id, dtu_code, panel_id, event_id)
    where event_id is not null;
create index idx_nms_patch_panel_event_facts_port_time
    on nms_patch_panel_event_facts(dtu_id, panel_id, port_no, payload_timestamp desc, id desc);

create table nms_alert_rule_hits (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    rule_code varchar(64) not null,
    severity_before varchar(32),
    severity_after varchar(32),
    window_started_at timestamp,
    window_ended_at timestamp,
    reason varchar(1000) not null,
    evidence_json jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now()
);
create index idx_nms_alert_rule_hits_alert_time on nms_alert_rule_hits(alert_id, created_at desc);

create table nms_alert_rule_hit_facts (
    rule_hit_id bigint not null references nms_alert_rule_hits(id) on delete cascade,
    fact_id bigint not null references nms_patch_panel_event_facts(id) on delete cascade,
    primary key(rule_hit_id, fact_id)
);

create table nms_timeline_entries (
    id bigserial primary key,
    entity_type varchar(64) not null,
    entity_id bigint not null,
    source_type varchar(64) not null,
    source_id bigint,
    event_type varchar(64) not null,
    event_at timestamp not null default now(),
    summary varchar(1000) not null,
    payload_json jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    unique(entity_type, entity_id, source_type, source_id)
);
create index idx_nms_timeline_entries_entity_time on nms_timeline_entries(entity_type, entity_id, event_at desc, id desc);

create unique index uk_work_orders_alert_id on work_orders(alert_id) where alert_id is not null;

-- Folded from V12__device_panel_samples_and_2u_switch.sql; retained in execution order to preserve the confirmed final behavior.
update device_models
set panel_image_url = case device_category
        when 'DTU' then '/device-panels/DTU-1U.png'
        when 'ELECTRONIC_PATCH_PANEL' then '/device-panels/PANEL-1U-24.png'
        when 'SWITCH' then '/device-panels/SWITCH-1U-24.png'
        else panel_image_url
    end,
    standard_width = 1000,
    standard_height = 120,
    updated_at = now()
where system_default = true
  and u_height = 1
  and panel_image_url in (
      '/device-panels/dtu.png',
      '/device-panels/panel.png',
      '/device-panels/switch.png'
  );

do $$
begin
    if exists (
        select 1
        from device_models model
        where lower(model.model_code) = lower('SW-2U')
          and not (
              model.system_default = true
              and model.device_category = 'SWITCH'
              and model.u_height = 2
          )
    ) then
        raise exception 'Cannot create system default SW-2U because the model code is already used';
    end if;
end $$;

insert into device_models(
    brand_id, model_code, device_category, panel_image_url, panel_layout,
    port_count, u_height, system_default, standard_width, standard_height,
    configuration_status, version, configured_at, remark
)
select brand.id, 'SW-2U', 'SWITCH', '/device-panels/SWITCH-2U-48.png', 'SWITCH_48_2U',
       48, 2, true, 1000, 240, 'READY', 0, now(), '系统默认2U 48口交换机型号'
from device_brands brand
where brand.code = 'SYSTEM_DEFAULT'
  and not exists (
      select 1 from device_models model where lower(model.model_code) = lower('SW-2U')
  );

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    original_width, original_height, x_px, y_px, width_px, height_px,
    x_ratio, y_ratio, width_ratio, height_ratio,
    visual_role, status
)
select model.id,
       series.port_order::text,
       'RJ45',
       series.port_order,
       case when series.port_order <= 24 then 1 else 2 end,
       case when series.port_order <= 24 then series.port_order else series.port_order - 24 end,
       3.8000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 3.6500,
       case when series.port_order <= 24 then 28.3000 else 76.7000 end,
       2.9000,
       18.3000,
       1000,
       240,
       23.5000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 36.5000,
       case when series.port_order <= 24 then 45.9600 else 162.1200 end,
       29.0000,
       43.9200,
       0.02350000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 0.03650000,
       case when series.port_order <= 24 then 0.19150000 else 0.67550000 end,
       0.02900000,
       0.18300000,
       'PORT',
       'TEMPLATE'
from device_models model
cross join generate_series(1, 48) as series(port_order)
where model.model_code = 'SW-2U'
  and model.system_default = true
  and not exists (
      select 1
      from device_model_ports port
      where port.model_id = model.id
        and port.port_order = series.port_order
        and port.visual_role = 'PORT'
  );

-- Folded from V13__switch_logical_and_observed_port_boundary.sql; retained in execution order to preserve the confirmed final behavior.
-- Keep configured device ports independent from SNMP-observed interfaces.

alter table nms_switch_ports
    add column if_type integer,
    add column physical_interface boolean not null default false,
    add column medium_type varchar(16) not null default 'UNKNOWN';

alter table nms_switch_ports
    add constraint ck_nms_switch_ports_medium_type
        check (medium_type in ('COPPER', 'FIBER', 'UNKNOWN'));

alter table nms_mac_policies
    add column device_port_id bigint references ports(id) on delete cascade;

-- An observed interface may disappear or be recreated after an SNMP model
-- change. Deleting it must not delete the policy anchored to a stable port.
alter table nms_mac_policies
    drop constraint nms_mac_policies_switch_port_id_fkey,
    add constraint nms_mac_policies_switch_port_id_fkey
        foreign key (switch_port_id) references nms_switch_ports(id) on delete set null;

update nms_mac_policies policy
set device_port_id = observed.device_port_id
from nms_switch_ports observed
where observed.id = policy.switch_port_id
  and observed.device_port_id is not null
  and observed.binding_method is distinct from 'IF_INDEX_EXACT'
  and policy.device_port_id is null;

update nms_mac_policies policy
set status = 'INACTIVE',
    remark = concat_ws('；', nullif(policy.remark, ''), '历史 ifIndex 端口关系不可靠，请重新选择配置端口'),
    updated_at = now()
from nms_switch_ports observed
where observed.id = policy.switch_port_id
  and observed.binding_method = 'IF_INDEX_EXACT'
  and policy.device_port_id is null;

-- Historical IF_INDEX_EXACT bindings assumed that ifIndex was the front-panel
-- port number. That is not guaranteed and must not participate in topology
-- evidence until a unique physical-interface binding is rebuilt. Policies
-- based only on that historical assumption are kept for audit but disabled;
-- they must be rebound explicitly to a configured device port.
update nms_switch_ports
set device_port_id = null,
    binding_method = null,
    medium_type = 'UNKNOWN'
where binding_method = 'IF_INDEX_EXACT';

create index idx_nms_mac_policies_device_port
    on nms_mac_policies(device_port_id);

-- Folded from V14__building_cad_import.sql; retained in execution order to preserve the confirmed final behavior.
-- Building-scoped, review-first multi-floor DXF import.
-- CAD parsing creates candidates only; business resources are written by an
-- explicit publish transaction after administrator review.

alter table map_assets
    add column asset_type varchar(32) not null default 'RASTER',
    add column source_type varchar(32) not null default 'MANUAL_UPLOAD',
    add column source_job_id bigint,
    add column source_sheet_id bigint,
    add column version_no integer not null default 1,
    add column is_active boolean not null default true,
    add column bounds_json jsonb not null default '{}'::jsonb,
    add column render_url varchar(500),
    add column checksum_sha256 varchar(64);

create index idx_map_assets_floor_active on map_assets(floor_id, is_active, version_no desc);

create table cad_import_jobs (
    id bigserial primary key,
    job_no varchar(64) not null unique,
    building_id bigint not null references buildings(id) on delete cascade,
    original_file_name varchar(255) not null,
    source_file_url varchar(500) not null,
    file_size bigint not null,
    checksum_sha256 varchar(64) not null,
    dxf_version varchar(32),
    drawing_scope varchar(32) not null default 'BUILDING_MULTI_FLOOR',
    status varchar(32) not null,
    progress integer not null default 0,
    summary_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    uploaded_by varchar(128) not null,
    reviewed_by varchar(128),
    reviewed_at timestamp,
    published_by varchar(128),
    published_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_import_jobs_status check (status in (
        'UPLOADING', 'UPLOADED', 'PARSING', 'NEEDS_REVIEW',
        'READY_TO_PUBLISH', 'PUBLISHING', 'PUBLISHED', 'FAILED', 'CANCELLED'
    )),
    constraint ck_cad_import_jobs_progress check (progress between 0 and 100)
);
create index idx_cad_import_jobs_building_time on cad_import_jobs(building_id, created_at desc);
create index idx_cad_import_jobs_status on cad_import_jobs(status, created_at desc);

create table cad_import_layers (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    layer_name varchar(255) not null,
    entity_count integer not null default 0,
    entity_types_json jsonb not null default '{}'::jsonb,
    visible boolean not null default true,
    selected boolean not null default true,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, layer_name)
);

create table cad_import_sheets (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    sheet_key varchar(128) not null,
    sheet_title varchar(255),
    floor_label varchar(64),
    professional_type varchar(32) not null default 'UNKNOWN',
    bounds_json jsonb not null default '{}'::jsonb,
    preview_url varchar(500),
    entity_count integer not null default 0,
    selected boolean not null default true,
    primary_floor_plan boolean not null default false,
    confidence numeric(6,4) not null default 0,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, sheet_key)
);
create index idx_cad_import_sheets_job on cad_import_sheets(job_id, id);

create table cad_floor_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_key varchar(64) not null,
    detected_label varchar(64),
    proposed_name varchar(128) not null,
    proposed_floor_no integer,
    floor_type varchar(32) not null default 'STANDARD',
    display_order integer not null default 0,
    action varchar(16) not null default 'CREATE',
    target_floor_id bigint references floors(id) on delete set null,
    primary_sheet_id bigint references cad_import_sheets(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, floor_key),
    constraint ck_cad_floor_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP'))
);
create index idx_cad_floor_candidates_job on cad_floor_candidates(job_id, display_order, id);

create table cad_room_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_candidate_id bigint not null references cad_floor_candidates(id) on delete cascade,
    source_entity_handle varchar(128),
    source_text varchar(255) not null,
    proposed_code varchar(64) not null,
    proposed_name varchar(128) not null,
    proposed_room_type varchar(32) not null default 'NORMAL',
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    action varchar(16) not null default 'CREATE',
    target_room_id bigint references rooms(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_room_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP')),
    constraint ck_cad_room_candidate_type check (proposed_room_type in ('NORMAL', 'WIRING'))
);
create index idx_cad_room_candidates_floor on cad_room_candidates(floor_candidate_id, id);

create table cad_info_point_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_candidate_id bigint not null references cad_floor_candidates(id) on delete cascade,
    room_candidate_id bigint references cad_room_candidates(id) on delete set null,
    source_entity_handle varchar(128),
    cad_local_id varchar(128),
    proposed_code varchar(64) not null,
    service_type varchar(32) not null default 'OTHER',
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    action varchar(16) not null default 'CREATE',
    target_info_point_id bigint references info_points(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_info_point_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP')),
    constraint ck_cad_info_point_candidate_service check (service_type in (
        'DATA', 'VOICE', 'ACCESS_CONTROL', 'SURVEILLANCE', 'AP', 'PRINTER', 'OTHER'
    ))
);
create index idx_cad_info_point_candidates_floor on cad_info_point_candidates(floor_candidate_id, id);
create index idx_cad_info_point_candidates_job on cad_info_point_candidates(job_id, id);

create table cad_symbol_mappings (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    source_pattern varchar(128) not null,
    service_type varchar(32) not null,
    enabled boolean not null default true,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, source_pattern)
);

create table cad_publish_batches (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    batch_no varchar(64) not null unique,
    status varchar(32) not null,
    result_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    published_by varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_publish_batch_status check (status in ('PUBLISHING', 'PUBLISHED', 'FAILED'))
);

create table cad_entity_bindings (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    candidate_type varchar(32) not null,
    candidate_id bigint not null,
    target_type varchar(32) not null,
    target_id bigint not null,
    source_entity_handle varchar(128),
    created_at timestamp not null default now(),
    unique(job_id, candidate_type, candidate_id)
);
create index idx_cad_entity_bindings_target on cad_entity_bindings(target_type, target_id);

alter table map_assets
    add constraint fk_map_assets_source_job
        foreign key (source_job_id) references cad_import_jobs(id) on delete set null,
    add constraint fk_map_assets_source_sheet
        foreign key (source_sheet_id) references cad_import_sheets(id) on delete set null,
    add constraint ck_map_assets_asset_type check (asset_type in ('RASTER', 'CAD_SVG', 'CAD_RASTER')),
    add constraint ck_map_assets_source_type check (source_type in ('MANUAL_UPLOAD', 'CAD_IMPORT'));

-- Folded from V15__cable_manager_device_type.sql; retained in execution order to preserve the confirmed final behavior.
-- Passive rack assets have no ports. Only model master data is seeded.
alter table device_models drop constraint ck_device_models_device_category;
alter table device_models add constraint ck_device_models_device_category
    check (device_category in ('SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU', 'CABLE_MANAGER'));
alter table device_models add constraint ck_device_models_cable_manager_ports
    check (device_category <> 'CABLE_MANAGER' or port_count = 0);

do $$
begin
    if exists (select 1 from device_models where lower(model_code) = lower('CABLE-1U')) then
        raise exception 'Cannot create system default CABLE-1U because the model code is already used';
    end if;
end $$;

insert into device_models (
    brand_id, model_code, device_category, panel_image_url, panel_layout,
    port_count, u_height, system_default, standard_width, standard_height,
    configuration_status, version, configured_at, remark
)
select id, 'CABLE-1U', 'CABLE_MANAGER', '/device-panels/CABLE-1U.png', 'CABLE_MANAGER',
       0, 1, true, 1000, 120, 'READY', 0, now(), '系统默认1U理线架型号，仅用于机柜占位，无端口'
from device_brands where code = 'SYSTEM_DEFAULT';

-- Folded from V16__cad_review_evidence.sql; retained in execution order to preserve the confirmed final behavior.
alter table cad_import_jobs add column parse_token varchar(36), add column review_version bigint not null default 0;
alter table cad_import_jobs add column manual_regions jsonb not null default '[]'::jsonb;
alter table cad_room_candidates
    add column source_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column source_x numeric, add column source_y numeric,
    add column confirmed boolean not null default false,
    add column coordinate_sheet_id bigint references cad_import_sheets(id) on delete set null;
alter table cad_info_point_candidates
    add column source_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column source_x numeric, add column source_y numeric,
    add column confirmed boolean not null default false,
    add column coordinate_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column merged_into_id bigint references cad_info_point_candidates(id) on delete set null;
-- Preserve the rule that any pre-publication review row must explicitly confirm
-- spatial evidence before it can return to READY_TO_PUBLISH.
update cad_import_jobs set status = 'NEEDS_REVIEW' where status = 'READY_TO_PUBLISH';
alter table cad_room_candidates alter column source_entity_handle type text;
alter table cad_info_point_candidates alter column source_entity_handle type text;
alter table cad_entity_bindings alter column source_entity_handle type text;

-- Folded from V17__confirmed_identity_legacy_cleanup_and_cad_rules.sql; retained in execution order to preserve the confirmed final behavior.
-- Confirmed baseline decisions C09, C10, C16 and C21.

-- A business device id identifies exactly one device across all sources and customers.
drop index if exists uk_devices_manual_device_id;
drop index if exists uk_devices_mqtt_identity;
create unique index uk_devices_device_id on devices(device_id);

-- A patch-panel asset is identified by its DTU and RS485 address. A rack/U move
-- does not change this key; changing either DTU or address creates a new asset.
alter table dtu_panels add column identity_key varchar(256);
update dtu_panels
set identity_key = dtu_id::varchar || ':' || coalesce(address::varchar, panel_id)
where identity_key is null;
alter table dtu_panels alter column identity_key set not null;
alter table dtu_panels drop constraint if exists dtu_panels_dtu_id_panel_id_key;
create unique index uk_dtu_panels_identity_key on dtu_panels(identity_key);
create index idx_dtu_panels_protocol_identity on dtu_panels(dtu_id, panel_id, active);

-- The old relation engine and inferred actual-link table have no remaining
-- product authority. Current planning and verification use planned_port_links
-- and planned_link_verifications.
drop trigger if exists trg_sync_nms_relation_expected_mapping on nms_port_relations;
drop function if exists sync_nms_relation_expected_mapping();
drop view if exists nms_relation_status_view;
alter table nms_mac_events drop column if exists relation_id;
alter table nms_mac_policies drop column if exists relation_id;
drop table if exists nms_terminal_macs;
drop table if exists nms_port_relations;
drop trigger if exists trg_actual_port_endpoint_unique on actual_port_links;
drop function if exists enforce_active_actual_port_endpoint();
drop table if exists actual_port_links;
delete from nms_service_health where component = 'CORRELATION_ENGINE';

-- Building-scoped maintainable CAD symbol rules. The source pattern uses '#'
-- as the numeric suffix placeholder, for example WL# or DATA-#.
create table cad_recognition_rules (
    id bigserial primary key,
    building_id bigint not null references buildings(id) on delete cascade,
    source_pattern varchar(128) not null,
    service_type varchar(32) not null,
    enabled boolean not null default true,
    created_by varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_recognition_rule_pattern check (
        length(source_pattern) - length(replace(source_pattern, '#', '')) = 1
    ),
    constraint ck_cad_recognition_rule_service check (service_type in (
        'DATA', 'VOICE', 'ACCESS_CONTROL', 'SURVEILLANCE', 'AP', 'PRINTER', 'OTHER'
    )),
    unique(building_id, source_pattern)
);
create index idx_cad_recognition_rules_building on cad_recognition_rules(building_id, enabled, id);
