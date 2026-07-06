create table if not exists cad_import_jobs (
    id bigserial primary key,
    job_no varchar(64) not null unique,
    file_name varchar(255) not null,
    file_type varchar(32) not null,
    storage_url varchar(512) not null,
    status varchar(32) not null default 'UPLOADED',
    target_type varchar(32) not null,
    target_id bigint not null,
    selected_layers_json text,
    calibration_json text,
    result_summary_json text,
    error_message text,
    operator_name varchar(128),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table if not exists cad_import_layers (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    cad_layer_name varchar(255) not null,
    entity_count integer not null default 0,
    entity_types_json text,
    bounds_json text,
    selected boolean not null default false,
    target_gis_layer_id bigint references gis_layers(id) on delete set null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique (job_id, cad_layer_name)
);

create table if not exists cad_import_failures (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    cad_layer_name varchar(255),
    entity_handle varchar(128),
    entity_type varchar(64),
    error_message text not null,
    raw_payload text,
    created_at timestamp not null default now()
);

create index if not exists idx_cad_import_jobs_status on cad_import_jobs(status);
create index if not exists idx_cad_import_jobs_target on cad_import_jobs(target_type, target_id);
create index if not exists idx_cad_import_layers_job on cad_import_layers(job_id);
create index if not exists idx_cad_import_failures_job on cad_import_failures(job_id);
