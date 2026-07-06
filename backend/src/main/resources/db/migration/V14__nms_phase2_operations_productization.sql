alter table alerts
    add column if not exists lifecycle_status varchar(32) not null default 'ACTIVE',
    add column if not exists merge_key varchar(255),
    add column if not exists occurrence_count integer not null default 1,
    add column if not exists recovered_at timestamp,
    add column if not exists closed_at timestamp,
    add column if not exists location_summary varchar(1000),
    add column if not exists last_payload jsonb not null default '{}'::jsonb;

create unique index if not exists uk_alerts_active_merge_key
    on alerts(merge_key)
    where lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING') and merge_key is not null;

create table if not exists nms_service_health (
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

insert into nms_service_health(component, display_name, enabled, status)
values
    ('MQTT_CONSUMER', 'MQTT Consumer', true, 'UNKNOWN'),
    ('SNMP_WORKER', 'SNMP Worker', true, 'UNKNOWN'),
    ('CORRELATION_ENGINE', '关联分析引擎', true, 'UNKNOWN'),
    ('MAC_ANALYZER', 'MAC 分析引擎', true, 'UNKNOWN'),
    ('VCT_ADAPTER', 'VCT 检测适配器', true, 'UNKNOWN'),
    ('SCHEDULER', '调度任务', true, 'UNKNOWN')
on conflict (component) do nothing;

create table if not exists nms_scheduler_runs (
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
create index if not exists idx_nms_scheduler_runs_job_time on nms_scheduler_runs(job_name, started_at desc);

create table if not exists nms_mac_policies (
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
create index if not exists idx_nms_mac_policies_relation on nms_mac_policies(relation_id);
create index if not exists idx_nms_mac_policies_switch_port on nms_mac_policies(switch_port_id);

create table if not exists nms_mac_policy_lists (
    id bigserial primary key,
    policy_id bigint not null references nms_mac_policies(id) on delete cascade,
    list_type varchar(32) not null,
    mac_address varchar(64) not null,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(policy_id, list_type, mac_address)
);
create index if not exists idx_nms_mac_policy_lists_mac on nms_mac_policy_lists(mac_address);

create table if not exists nms_mac_analysis_runs (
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
create index if not exists idx_nms_mac_analysis_runs_started on nms_mac_analysis_runs(started_at desc);

alter table nms_mac_events
    add column if not exists severity varchar(32) not null default 'warning',
    add column if not exists closed_at timestamp,
    add column if not exists detail_json jsonb not null default '{}'::jsonb;

create table if not exists nms_vct_jobs (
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
create index if not exists idx_nms_vct_jobs_switch_port_time on nms_vct_jobs(switch_port_id, requested_at desc);
create index if not exists idx_nms_vct_jobs_status on nms_vct_jobs(status);

alter table nms_vct_test_records
    add column if not exists job_id bigint references nms_vct_jobs(id) on delete set null,
    add column if not exists test_status varchar(64) not null default 'UNKNOWN',
    add column if not exists error_message varchar(2000),
    add column if not exists trigger_alert_id bigint references alerts(id) on delete set null,
    add column if not exists trigger_work_order_id bigint;

create table if not exists nms_role_permissions (
    id bigserial primary key,
    role varchar(32) not null,
    permission varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(role, permission)
);

insert into nms_role_permissions(role, permission)
values
    ('ADMIN', '*'),
    ('OPERATOR', 'alerts:write'),
    ('OPERATOR', 'commands:write'),
    ('OPERATOR', 'snmp:write'),
    ('OPERATOR', 'mac:write'),
    ('OPERATOR', 'vct:write'),
    ('VIEWER', 'read:*')
on conflict (role, permission) do nothing;

create table if not exists nms_user_modes (
    id bigserial primary key,
    user_id bigint references app_user(id) on delete cascade,
    mode varchar(32) not null default 'COMMAND',
    updated_at timestamp not null default now(),
    unique(user_id)
);
