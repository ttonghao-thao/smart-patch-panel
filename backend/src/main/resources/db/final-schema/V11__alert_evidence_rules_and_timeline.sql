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
