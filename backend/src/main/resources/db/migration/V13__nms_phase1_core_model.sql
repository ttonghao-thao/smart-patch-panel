create table if not exists nms_customers (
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

insert into nms_customers(customer_code, customer_name, remark)
values ('CUST_001', '默认客户', '系统默认 NMS 客户')
on conflict (customer_code) do nothing;

create table if not exists nms_mib_profiles (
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

insert into nms_mib_profiles(vendor, profile_name, capability_json, remark)
values
    ('Huawei', 'Huawei Standard SNMP Profile', '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":false}'::jsonb, '华为交换机标准 MIB 能力模板'),
    ('H3C', 'H3C Standard SNMP Profile', '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":false}'::jsonb, 'H3C 交换机标准 MIB 能力模板'),
    ('ZTE', 'ZTE Standard SNMP Profile', '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":false}'::jsonb, '中兴交换机标准 MIB 能力模板'),
    ('Inspur', 'Inspur Standard SNMP Profile', '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":false}'::jsonb, '浪潮交换机标准 MIB 能力模板'),
    ('Ruijie', 'Ruijie Standard SNMP Profile', '{"ifStatus":true,"macTable":true,"vlan":true,"lldp":true,"vct":true}'::jsonb, '锐捷交换机标准 MIB 能力模板')
on conflict (vendor, profile_name) do nothing;

create table if not exists nms_switches (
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
create index if not exists idx_nms_switches_customer on nms_switches(customer_id);
create index if not exists idx_nms_switches_ip on nms_switches(mgmt_ip);
create index if not exists idx_nms_switches_status on nms_switches(online_status);

create table if not exists nms_switch_ports (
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
create index if not exists idx_nms_switch_ports_status on nms_switch_ports(status);
create index if not exists idx_nms_switch_ports_oper on nms_switch_ports(oper_status);

create table if not exists nms_patch_panels (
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
create index if not exists idx_nms_patch_panels_dtu on nms_patch_panels(dtu_id);
create index if not exists idx_nms_patch_panels_rack on nms_patch_panels(rack_id);

create table if not exists nms_dtu_rs485_nodes (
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
create index if not exists idx_nms_rs485_dtu_position on nms_dtu_rs485_nodes(dtu_id, bus_no, chain_position);
create index if not exists idx_nms_rs485_panel_id on nms_dtu_rs485_nodes(panel_id);

create table if not exists nms_patch_panel_ports (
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
create index if not exists idx_nms_panel_ports_panel on nms_patch_panel_ports(panel_id, port_no);
create index if not exists idx_nms_panel_ports_status on nms_patch_panel_ports(physical_status, compliance_status);
create index if not exists idx_nms_panel_ports_jumper on nms_patch_panel_ports(actual_jumper_uid, expected_jumper_uid);

create table if not exists nms_jumpers (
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

create table if not exists nms_port_relations (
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
create index if not exists idx_nms_port_relations_info_point on nms_port_relations(info_point_id);
create index if not exists idx_nms_port_relations_panel_port on nms_port_relations(patch_panel_port_id);
create index if not exists idx_nms_port_relations_switch_port on nms_port_relations(switch_port_id);
create index if not exists idx_nms_port_relations_status on nms_port_relations(relation_status);

create table if not exists nms_terminal_macs (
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
create index if not exists idx_nms_terminal_macs_mac on nms_terminal_macs(mac_address);
create index if not exists idx_nms_terminal_macs_relation on nms_terminal_macs(relation_id);

create table if not exists nms_mac_snapshots (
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
create index if not exists idx_nms_mac_snapshots_time on nms_mac_snapshots(snapshot_time desc);
create index if not exists idx_nms_mac_snapshots_switch_port on nms_mac_snapshots(switch_port_id);

create table if not exists nms_mac_events (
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
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_nms_mac_events_type_time on nms_mac_events(event_type, event_time desc);
create index if not exists idx_nms_mac_events_mac on nms_mac_events(mac_address);

create table if not exists nms_vct_test_records (
    id bigserial primary key,
    customer_id bigint references nms_customers(id) on delete set null,
    switch_id bigint references nms_switches(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    trigger_type varchar(64) not null default 'MANUAL',
    pair_status_json jsonb not null default '{}'::jsonb,
    cable_length_m numeric(10,2),
    fault_distance_m numeric(10,2),
    raw_result jsonb not null default '{}'::jsonb,
    result_status varchar(64) not null default 'UNKNOWN',
    tested_by varchar(128),
    test_time timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_nms_vct_switch_port_time on nms_vct_test_records(switch_port_id, test_time desc);

create table if not exists nms_operation_logs (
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
create index if not exists idx_nms_operation_logs_action_time on nms_operation_logs(action, created_at desc);

create table if not exists nms_system_configs (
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

create table if not exists nms_alarm_actions (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    action varchar(64) not null,
    operator_name varchar(128),
    message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_nms_alarm_actions_alert on nms_alarm_actions(alert_id, created_at desc);

create table if not exists nms_alarm_push_records (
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
create index if not exists idx_nms_alarm_push_alert on nms_alarm_push_records(alert_id, created_at desc);

alter table dtu_port_states
    add column if not exists raw_dtu_status varchar(64) not null default 'UNKNOWN',
    add column if not exists physical_status varchar(64) not null default 'UNKNOWN',
    add column if not exists compliance_status varchar(64) not null default 'UNKNOWN',
    add column if not exists active_alarm_type varchar(128),
    add column if not exists alarm_active boolean not null default false,
    add column if not exists last_payload_timestamp bigint;

drop index if exists uk_mqtt_messages_msg_id;
create unique index if not exists uk_mqtt_messages_customer_dtu_msg_id
    on mqtt_messages(coalesce(customer_id, ''), coalesce(dtu_code, ''), msg_id)
    where msg_id is not null;

create or replace view nms_relation_status_view as
select
    r.id,
    r.relation_code,
    c.customer_code,
    ip.code as info_point_code,
    ip.name as info_point_name,
    pp.panel_code,
    pp.panel_name,
    ppp.port_no as patch_port_no,
    ppp.physical_status,
    ppp.compliance_status,
    ppp.actual_jumper_uid,
    ppp.expected_jumper_uid as panel_expected_jumper_uid,
    sw.switch_code,
    sw.switch_name,
    sp.if_name,
    sp.oper_status,
    sp.admin_status,
    sp.last_mac,
    r.expected_jumper_uid,
    r.port_role,
    r.mac_policy,
    r.mac_limit,
    case
        when r.patch_panel_port_id is null or r.switch_port_id is null then 'UNBOUND'
        when coalesce(ppp.alarm_active, false) = true and ppp.active_alarm_type is not null then ppp.active_alarm_type
        when ppp.compliance_status in ('ILLEGAL_CONNECT', 'ILLEGAL_DISCONNECT', 'CONFLICT') then ppp.compliance_status
        when sp.admin_status = 'DOWN' then 'SWITCH_ADMIN_DOWN'
        when sp.oper_status = 'DOWN' then 'SWITCH_LINK_DOWN'
        when r.expected_jumper_uid is not null
            and ppp.actual_jumper_uid is not null
            and r.expected_jumper_uid <> ppp.actual_jumper_uid then 'PANEL_ILLEGAL_CONNECT'
        when r.expected_jumper_uid is not null
            and (ppp.actual_jumper_uid is null or ppp.actual_jumper_uid = '') then 'PANEL_DISCONNECTED'
        when ppp.physical_status in ('CONNECTED', 'NORMAL', 'ONLINE') and sp.oper_status in ('UP', 'UNKNOWN') then 'NORMAL'
        else coalesce(r.relation_status, 'UNKNOWN')
    end as computed_status,
    greatest(
        coalesce(r.updated_at, timestamp '1970-01-01'),
        coalesce(ppp.updated_at, timestamp '1970-01-01'),
        coalesce(sp.updated_at, timestamp '1970-01-01')
    ) as updated_at
from nms_port_relations r
left join nms_customers c on c.id = r.customer_id
left join info_points ip on ip.id = r.info_point_id
left join nms_patch_panels pp on pp.id = r.patch_panel_id
left join nms_patch_panel_ports ppp on ppp.id = r.patch_panel_port_id
left join nms_switches sw on sw.id = r.switch_id
left join nms_switch_ports sp on sp.id = r.switch_port_id;
