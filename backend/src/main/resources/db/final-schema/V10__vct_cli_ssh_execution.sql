create table nms_switch_cli_configs (
    switch_id bigint primary key references nms_switches(id) on delete cascade,
    vendor_profile varchar(32) not null,
    ssh_port integer not null default 22,
    username varchar(128) not null,
    encrypted_password text not null,
    host_key_fingerprint varchar(255) not null,
    connect_timeout_seconds integer not null default 10,
    command_timeout_seconds integer not null default 45,
    enabled boolean not null default true,
    last_test_status varchar(32) not null default 'NOT_TESTED',
    last_test_message varchar(1000),
    last_tested_at timestamp,
    created_by varchar(128),
    updated_by varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_nms_switch_cli_vendor_profile check (vendor_profile in ('HUAWEI_VRP', 'H3C_COMWARE', 'CISCO_IOS')),
    constraint ck_nms_switch_cli_ssh_port check (ssh_port between 1 and 65535),
    constraint ck_nms_switch_cli_connect_timeout check (connect_timeout_seconds between 3 and 60),
    constraint ck_nms_switch_cli_command_timeout check (command_timeout_seconds between 10 and 180),
    constraint ck_nms_switch_cli_username_not_blank check (btrim(username) <> ''),
    constraint ck_nms_switch_cli_password_not_blank check (btrim(encrypted_password) <> ''),
    constraint ck_nms_switch_cli_fingerprint_not_blank check (btrim(host_key_fingerprint) <> '')
);

alter table nms_vct_jobs
    add column execution_mode varchar(32) not null default 'SSH_CLI',
    add column command_profile varchar(32),
    add column started_at timestamp,
    add column result_json jsonb not null default '{}'::jsonb,
    add column message varchar(1000);

create unique index uk_nms_vct_jobs_active_switch
    on nms_vct_jobs(switch_id)
    where status in ('PENDING', 'RUNNING');

create index idx_nms_vct_jobs_requested_at on nms_vct_jobs(requested_at desc);
