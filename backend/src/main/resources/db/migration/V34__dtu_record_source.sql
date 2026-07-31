alter table dtu_controllers
    add column record_source varchar(32) not null default 'CUSTOM',
    add column discovery_request_id varchar(128),
    add column discovered_at timestamp;

alter table dtu_controllers
    add constraint chk_dtu_controllers_record_source
        check (record_source in ('CUSTOM', 'DISCOVERED'));

create index idx_dtu_controllers_record_source
    on dtu_controllers(record_source);
