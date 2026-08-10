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
