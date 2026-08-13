-- P1 operations closure: immutable port event facts, explainable alert-rule hits,
-- broadcast CONFIG tasks and per-DTU responses.  V1 remains the immutable empty-db baseline.

create table nms_patch_panel_event_facts (
    id bigserial primary key,
    customer_code varchar(128) not null,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    panel_id varchar(128) not null,
    port_no integer not null,
    event_id varchar(128) not null,
    mqtt_msg_id varchar(128) not null,
    event_type varchar(32) not null,
    jumper_uid varchar(128),
    previous_jumper_uid varchar(128),
    payload_timestamp bigint,
    received_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(customer_code, dtu_id, panel_id, event_id)
);
create index idx_nms_port_event_facts_port_time
    on nms_patch_panel_event_facts(dtu_id, panel_id, port_no, payload_timestamp desc);
create index idx_nms_port_event_facts_uid_time
    on nms_patch_panel_event_facts(customer_code, jumper_uid, payload_timestamp desc)
    where jumper_uid is not null;

create table nms_alert_rule_hits (
    id bigserial primary key,
    alert_id bigint references alerts(id) on delete cascade,
    rule_code varchar(64) not null,
    source_event_fact_id bigint references nms_patch_panel_event_facts(id) on delete set null,
    participant_port_ids jsonb not null default '[]'::jsonb,
    window_started_at timestamp,
    window_ended_at timestamp,
    evidence jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_nms_alert_rule_hits_alert on nms_alert_rule_hits(alert_id, created_at desc);

create table mqtt_broadcast_config_tasks (
    id bigserial primary key,
    request_id varchar(128) not null unique,
    customer_id varchar(128) not null,
    config_version varchar(128) not null,
    force_apply boolean not null default false,
    items jsonb not null,
    status varchar(32) not null default 'PUBLISHING',
    target_count integer not null default 0,
    success_count integer not null default 0,
    failed_count integer not null default 0,
    timeout_count integer not null default 0,
    published_at timestamp,
    response_deadline_at timestamp not null,
    error_message varchar(1000),
    issued_by varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_broadcast_config_task_status check (status in ('PUBLISHING', 'PUBLISHED', 'COMPLETED', 'PARTIAL', 'FAILED'))
);
create index idx_mqtt_broadcast_config_tasks_created on mqtt_broadcast_config_tasks(created_at desc);

create table mqtt_broadcast_config_targets (
    id bigserial primary key,
    task_id bigint not null references mqtt_broadcast_config_tasks(id) on delete cascade,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    customer_id varchar(128) not null,
    dtu_code varchar(128) not null,
    status varchar(32) not null default 'PENDING',
    response_msg_id varchar(128),
    applied_version varchar(128),
    applied_items jsonb not null default '[]'::jsonb,
    restart_required boolean,
    error_code integer,
    error_message varchar(1000),
    responded_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(task_id, dtu_id),
    constraint chk_mqtt_broadcast_config_target_status check (status in ('PENDING', 'SUCCESS', 'FAILED', 'TIMEOUT'))
);
create index idx_mqtt_broadcast_config_targets_task on mqtt_broadcast_config_targets(task_id, status);

-- Repeated clicks must return the same alert work order. A closed order remains part
-- of the alert history; a new incident will create a new alert after recovery.
create unique index uk_work_orders_alert_source
    on work_orders(alert_id)
    where alert_id is not null and source_type = 'ALERT';
