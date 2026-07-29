alter table mqtt_client_configs
    add column if not exists connection_status varchar(16) not null default 'UNKNOWN',
    add column if not exists last_tested_at timestamp,
    add column if not exists last_test_message text;

alter table mqtt_client_configs
    drop constraint if exists chk_mqtt_client_configs_connection_status;

alter table mqtt_client_configs
    add constraint chk_mqtt_client_configs_connection_status
        check (connection_status in ('UNKNOWN', 'NORMAL', 'ABNORMAL'));
