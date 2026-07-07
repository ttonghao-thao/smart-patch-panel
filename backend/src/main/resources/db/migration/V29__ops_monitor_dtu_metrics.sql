create table if not exists dtu_status_metric_readings (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete cascade,
    customer_id varchar(128),
    cpu_usage numeric(5, 2),
    memory_usage numeric(5, 2),
    hardware_temperature numeric(10, 2),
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

create index if not exists idx_dtu_status_metric_readings_dtu_time
    on dtu_status_metric_readings(dtu_id, sample_time desc);

create index if not exists idx_dtu_status_metric_readings_customer_time
    on dtu_status_metric_readings(customer_id, sample_time desc);

create index if not exists idx_dtu_env_readings_created_time
    on dtu_env_readings(created_at desc);
