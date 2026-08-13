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
