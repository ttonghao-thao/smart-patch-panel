create table dtu_config_tasks (
    id bigserial primary key,
    customer_id varchar(128) not null,
    scope varchar(8) not null check (scope in ('ALL', 'SELECTED')),
    config_version varchar(128) not null,
    items jsonb not null check (jsonb_typeof(items) = 'object'),
    force_apply boolean not null,
    issued_by varchar(128) not null,
    request_key uuid not null,
    created_at timestamp not null default clock_timestamp(),
    started_at timestamp,
    last_retry_at timestamp,
    unique (issued_by, request_key)
);
create index idx_dtu_config_tasks_history on dtu_config_tasks(customer_id, id desc);
create index idx_dtu_config_tasks_version on dtu_config_tasks(customer_id, config_version);

create table dtu_config_task_targets (
    id bigserial primary key,
    task_id bigint not null references dtu_config_tasks(id),
    dtu_id bigint not null,
    dtu_code varchar(128) not null,
    dtu_name varchar(255),
    unique (task_id, dtu_id),
    unique (id, dtu_id)
);
create index idx_dtu_config_targets_device on dtu_config_task_targets(dtu_id, task_id desc);

create table dtu_config_retry_requests (
    task_id bigint not null references dtu_config_tasks(id),
    request_key uuid not null,
    issued_by varchar(128) not null,
    requested_targets jsonb not null,
    result jsonb not null,
    created_at timestamp not null default clock_timestamp(),
    primary key (task_id, request_key)
);

create table dtu_config_attempts (
    id bigserial primary key,
    target_id bigint not null,
    dtu_id bigint not null,
    foreign key (target_id, dtu_id) references dtu_config_task_targets(id, dtu_id),
    attempt_no integer not null check (attempt_no > 0),
    round_no integer not null check (round_no > 0),
    status varchar(20) not null check (status in ('PENDING', 'PUBLISHING', 'WAITING_RESPONSE',
        'SUCCESS', 'PUBLISH_FAILED', 'EXECUTION_FAILED', 'UNKNOWN')),
    message_id varchar(128) not null,
    operation_id bigint references mqtt_broadcast_operations(id),
    command_id bigint unique references commands(id),
    issued_by varchar(128) not null,
    created_at timestamp not null default clock_timestamp(),
    expires_at timestamp not null,
    published_at timestamp,
    responded_at timestamp,
    completed_at timestamp,
    response_id bigint references mqtt_messages(id) on delete set null,
    error_code integer,
    error_message varchar(1000),
    actual_version varchar(128),
    unique (target_id, attempt_no),
    unique (dtu_id, message_id),
    check (num_nonnulls(operation_id, command_id) = 1)
);

create unique index uk_dtu_config_attempt_open on dtu_config_attempts(dtu_id)
    where status in ('PENDING', 'PUBLISHING', 'WAITING_RESPONSE');
create index idx_dtu_config_attempt_expiry on dtu_config_attempts(expires_at)
    where status in ('PENDING', 'PUBLISHING', 'WAITING_RESPONSE');
create index idx_dtu_config_attempt_message on dtu_config_attempts(message_id);
create index idx_dtu_config_attempt_broadcast on dtu_config_attempts(operation_id) where operation_id is not null;

create view dtu_config_target_status as
select target.*, current.id as attempt_id, current.attempt_no, current.round_no,
       case when current.status in ('PUBLISHING', 'WAITING_RESPONSE') then current.status
            when success.id is not null then 'SUCCESS' else current.status end as status,
       current.completed_at, coalesce(success.actual_version, current.actual_version) as actual_version
from dtu_config_task_targets target
join lateral (
    select * from dtu_config_attempts a where a.target_id = target.id order by a.attempt_no desc limit 1
) current on true
left join lateral (
    select a.id, a.actual_version from dtu_config_attempts a
    where a.target_id = target.id and a.status = 'SUCCESS' order by a.attempt_no desc limit 1
) success on true;

create view dtu_config_task_summary as
select task.*, 'CFG-' || task.id as task_no, totals.target_count, totals.success_count,
       totals.failed_count, totals.unknown_count, totals.waiting_count,
       case when totals.waiting_count > 0 then 'IN_PROGRESS'
            when totals.success_count = totals.target_count then 'SUCCESS'
            when totals.success_count > 0 then 'PARTIAL_SUCCESS'
            when totals.failed_count = totals.target_count then 'FAILED'
            when totals.unknown_count = totals.target_count then 'UNKNOWN'
            else 'INCOMPLETE' end as status,
       case when totals.waiting_count = 0 then totals.completed_at end as current_round_completed_at
from dtu_config_tasks task
join lateral (
    select count(*) as target_count,
           count(*) filter (where status = 'SUCCESS') as success_count,
           count(*) filter (where status in ('PUBLISH_FAILED', 'EXECUTION_FAILED')) as failed_count,
           count(*) filter (where status = 'UNKNOWN') as unknown_count,
           count(*) filter (where status in ('PENDING', 'PUBLISHING', 'WAITING_RESPONSE')) as waiting_count,
           max(completed_at) as completed_at
    from dtu_config_target_status target where target.task_id = task.id
) totals on totals.target_count > 0;

-- A recorded response reaches this trigger only after protocol and DTU identity validation.
-- The MQTT transaction rolls back both the raw packet and this projection if inbound processing fails.
create function spp_dtu_config_response()
returns trigger language plpgsql as $$
declare
    response jsonb := new.payload->'payload';
    reported_version text := response->'result'->>'applied_version';
    applied_items jsonb := response->'result'->'applied_items';
    next_status text;
    failure text;
    code integer;
    matched record;
begin
    if coalesce(response->>'command', '') not in ('BROADCAST_CONFIG', 'APPLY_DTU_CONFIG') then
        return new;
    end if;
    select a.id, task.config_version, task.items into matched
    from dtu_config_attempts a
    join dtu_config_task_targets target on target.id = a.target_id
    join dtu_config_tasks task on task.id = target.task_id
    where a.message_id = response->>'original_msg_id'
      and target.dtu_code = new.dtu_code and task.customer_id = new.customer_id
      and ((a.operation_id is not null and response->>'command' = 'BROADCAST_CONFIG')
        or (a.command_id is not null and response->>'command' = 'APPLY_DTU_CONFIG'));
    if not found then
        return new;
    end if;

    perform pg_advisory_xact_lock(hashtextextended(new.customer_id, 6489135));
    code := (response->>'error_code')::integer;
    if response->'success' = 'false'::jsonb and code <> 0 then
        next_status := 'EXECUTION_FAILED';
        failure := response->>'error_message';
    elsif response->'success' = 'true'::jsonb and code = 0
       and (reported_version is null or reported_version = matched.config_version)
       and (applied_items is null or applied_items = '[]'::jsonb or (
           jsonb_typeof(applied_items) = 'array'
           and applied_items @> (select coalesce(jsonb_agg(key), '[]'::jsonb) from jsonb_object_keys(matched.items) as key)
       )) then
        next_status := 'SUCCESS';
    else
        next_status := 'UNKNOWN';
        failure := '回包中的执行状态、版本或参数范围无法确认';
    end if;

    update dtu_config_attempts set status = next_status, response_id = new.id,
        responded_at = new.received_at, completed_at = clock_timestamp(), error_code = code,
        error_message = left(failure, 1000), actual_version = left(reported_version, 128)
    where id = matched.id and status in ('PUBLISHING', 'WAITING_RESPONSE', 'UNKNOWN')
      and (response_id is null or (status = 'UNKNOWN' and next_status <> 'UNKNOWN'));
    return new;
end;
$$;

create trigger spp_dtu_config_response after insert on mqtt_messages
    for each row when (new.direction = 'UPLINK' and new.message_type = 'RESPONSE' and new.processed_status = 'PROCESSED')
    execute function spp_dtu_config_response();
