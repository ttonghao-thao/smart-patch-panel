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
