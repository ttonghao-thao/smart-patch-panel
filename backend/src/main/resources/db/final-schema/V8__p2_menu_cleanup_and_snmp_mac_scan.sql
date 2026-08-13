-- P2 navigation cleanup removes disconnected demo/history modules. The rack
-- planning tables, floor maps and real RFID + SNMP verification data remain.

delete from scan_results;
delete from scan_jobs;

alter table scan_jobs
    add column start_ip varchar(64),
    add column end_ip varchar(64),
    add column operator_name varchar(128),
    add column error_message varchar(1000);

alter table scan_results
    add column switch_id bigint references nms_switches(id) on delete cascade,
    add column switch_port_id bigint references nms_switch_ports(id) on delete set null,
    add column if_index integer,
    add column snmp_version varchar(16),
    add column snapshot_time timestamp not null default now();

alter table scan_results
    alter column job_id set not null,
    alter column switch_id set not null;

alter table nms_mac_snapshots
    add column scan_job_id bigint references scan_jobs(id) on delete set null;

create index idx_scan_jobs_created_at on scan_jobs(created_at desc);
create index idx_scan_results_job on scan_results(job_id, id);
create index idx_nms_mac_snapshots_scan_job on nms_mac_snapshots(scan_job_id)
    where scan_job_id is not null;
create unique index uk_scan_results_job_mac_port
    on scan_results(job_id, switch_id, if_index, mac_address, coalesce(vlan, ''));

drop table if exists webhook_deliveries;
drop table if exists webhook_configs;
drop table if exists integration_configs;
drop table if exists capacity_suggestions;
drop table if exists analysis_snapshots;
drop table if exists inspection_exceptions;
drop table if exists inspection_records;
drop table if exists inspection_tasks;
drop table if exists cad_import_failures;
drop table if exists cad_import_layers;
drop table if exists cad_import_jobs;
drop table if exists gis_features;
drop table if exists gis_layers;
drop table if exists fiber_core_bindings;
drop table if exists fiber_cores;
drop table if exists optical_cables;
drop table if exists cable_paths;
drop table if exists ducts;
drop table if exists building_geo;
drop table if exists campuses;
drop table if exists rack_layouts;
drop table if exists room_layouts;
drop table if exists link_comparisons;
drop table if exists dynamic_links;
drop table if exists dynamic_link_events;
drop table if exists links;
