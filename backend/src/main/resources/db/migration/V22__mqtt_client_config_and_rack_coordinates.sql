create table if not exists mqtt_client_configs (
    id bigserial primary key,
    config_name varchar(128) not null,
    broker_uri varchar(255) not null,
    client_id varchar(128) not null,
    username varchar(128),
    password varchar(255),
    root_topic varchar(128) not null default '线架系统',
    default_customer_id varchar(64) not null default 'CUST_001',
    qos integer not null default 1,
    keep_alive_seconds integer not null default 60,
    clean_session boolean not null default true,
    tls_enabled boolean not null default false,
    enabled boolean not null default false,
    status varchar(32) not null default 'INACTIVE',
    remark text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_client_configs_qos check (qos between 0 and 2),
    constraint chk_mqtt_client_configs_keep_alive check (keep_alive_seconds between 10 and 300)
);

create unique index if not exists uk_mqtt_client_configs_name on mqtt_client_configs(config_name);

insert into mqtt_client_configs(
    config_name, broker_uri, client_id, root_topic, default_customer_id,
    qos, keep_alive_seconds, clean_session, tls_enabled, enabled, status, remark
)
values (
    '默认 MQTT 客户端',
    'tcp://mosquitto:1883',
    'smart-patch-panel-nms',
    '线架系统',
    'CUST_001',
    1,
    60,
    true,
    false,
    true,
    'ACTIVE',
    'NMS 作为客户端连接 MQTT Broker 的运行配置；Broker 服务自身仍由 docker-compose 管理。'
)
on conflict (config_name) do nothing;
