alter table notification_configs add column smtp_security varchar(24) not null default 'STARTTLS_OPTIONAL'
    check (smtp_security in ('NONE', 'STARTTLS_OPTIONAL', 'STARTTLS', 'TLS'));
alter table notification_events add column issued_by varchar(128), add column sent_at timestamp,
    add column alert_id bigint references alerts(id) on delete set null;
alter table commands add column control_test boolean not null default false;
create index idx_notification_events_status_time on notification_events(status, created_at desc);
create index idx_commands_control_test on commands(id desc) where control_test;

-- Existing access rules already distinguish OPERATOR. Allow assigning that role to managed accounts.
alter table app_user drop constraint ck_app_user_role;
alter table app_user add constraint ck_app_user_role check (role in ('SUPER_ADMIN', 'ADMIN', 'OPERATOR'));
