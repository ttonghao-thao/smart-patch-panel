alter table scan_jobs
    add column parent_job_id bigint references scan_jobs(id) on delete set null,
    add column unknown_count integer not null default 0,
    add column target_mode varchar(16);

create table scan_job_targets (
    id bigserial primary key,
    job_id bigint not null references scan_jobs(id) on delete cascade,
    device_id bigint references devices(id) on delete set null,
    switch_id bigint references nms_switches(id) on delete set null,
    device_code varchar(128) not null,
    ip_address varchar(64) not null,
    status varchar(16) not null default 'PENDING',
    started_at timestamp,
    finished_at timestamp,
    mac_count integer,
    error_code varchar(40),
    error_message varchar(1000),
    constraint ck_scan_job_target_status check (status in ('PENDING', 'RUNNING', 'SUCCESS', 'FAILED', 'UNKNOWN')),
    unique (job_id, device_id)
);

create unique index uk_scan_targets_active_device on scan_job_targets(device_id)
    where status in ('PENDING', 'RUNNING');
create index idx_scan_targets_job_status on scan_job_targets(job_id, status, id);

alter table nms_switches add column last_successful_poll_at timestamp;
update nms_switches
set last_successful_poll_at = last_poll_time
where online_status = 'ONLINE' and last_poll_time is not null;

alter table nms_mac_snapshots add column device_port_id bigint references ports(id) on delete set null;
alter table scan_results add column device_port_id bigint references ports(id) on delete set null;
alter table nms_mac_events
    add column device_port_id bigint references ports(id) on delete set null,
    add column switch_id bigint references nms_switches(id) on delete set null;
alter table nms_vct_jobs add column device_port_id bigint references ports(id) on delete set null;

create index idx_mac_snapshots_switch_time on nms_mac_snapshots(switch_id, snapshot_time desc);
create index idx_mac_snapshots_normalized_mac on nms_mac_snapshots
    ((regexp_replace(upper(btrim(mac_address)), '[:.-]', '', 'g')), snapshot_time desc);
create index idx_mac_events_time on nms_mac_events(event_time desc, id desc);
create index idx_vct_jobs_device_port on nms_vct_jobs(device_port_id, requested_at desc);

alter table nms_vct_jobs
    add column target_if_name varchar(128),
    add column target_mgmt_ip varchar(64),
    add column target_fingerprint varchar(256);

alter table scan_results
    alter column switch_id drop not null,
    drop constraint scan_results_switch_id_fkey,
    add constraint scan_results_switch_id_fkey foreign key (switch_id) references nms_switches(id) on delete set null;
