alter table dtu_controllers
    add column if not exists customer_id varchar(128),
    add column if not exists hardware_version varchar(64),
    add column if not exists panel_count integer,
    add column if not exists network_type varchar(32),
    add column if not exists signal_strength integer,
    add column if not exists uptime_ms bigint,
    add column if not exists mqtt_connected boolean not null default false,
    add column if not exists rs485_status varchar(32),
    add column if not exists panel_online integer not null default 0,
    add column if not exists panel_offline integer not null default 0,
    add column if not exists last_register_at timestamp;

alter table commands
    add column if not exists mqtt_msg_id varchar(128),
    add column if not exists customer_id varchar(128),
    add column if not exists dtu_code varchar(128),
    add column if not exists target_panel_id varchar(128),
    add column if not exists error_code integer,
    add column if not exists error_message varchar(1000),
    add column if not exists published_at timestamp,
    add column if not exists responded_at timestamp;

create table if not exists mqtt_messages (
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

create unique index if not exists uk_mqtt_messages_msg_id
    on mqtt_messages(msg_id)
    where msg_id is not null;
create index if not exists idx_mqtt_messages_dtu_type
    on mqtt_messages(dtu_code, message_type, received_at desc);
create index if not exists idx_mqtt_messages_topic_time
    on mqtt_messages(topic, received_at desc);

create table if not exists dtu_panels (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    panel_id varchar(128) not null,
    address integer,
    position integer,
    online boolean not null default false,
    last_poll_time timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique (dtu_id, panel_id)
);
create index if not exists idx_dtu_panels_panel_id on dtu_panels(panel_id);
create index if not exists idx_dtu_panels_online on dtu_panels(online);

create table if not exists dtu_port_states (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    panel_id varchar(128) not null,
    port_id integer not null,
    status varchar(32) not null default 'UNKNOWN',
    jumper_uid varchar(32),
    previous_jumper_uid varchar(32),
    last_event_id varchar(128),
    last_seen_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique (dtu_id, panel_id, port_id)
);
create index if not exists idx_dtu_port_states_status on dtu_port_states(status);
create index if not exists idx_dtu_port_states_jumper_uid on dtu_port_states(jumper_uid);

create table if not exists dtu_env_readings (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    temperature numeric(10, 2),
    humidity numeric(10, 2),
    sensor_update_time timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_dtu_env_readings_dtu_time on dtu_env_readings(dtu_id, sensor_update_time desc);

create index if not exists idx_commands_mqtt_msg_id on commands(mqtt_msg_id);
create index if not exists idx_commands_dtu_code_status on commands(dtu_code, status);
