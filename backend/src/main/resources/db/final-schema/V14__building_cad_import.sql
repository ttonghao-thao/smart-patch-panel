-- Building-scoped, review-first multi-floor DXF import.
-- CAD parsing creates candidates only; business resources are written by an
-- explicit publish transaction after administrator review.

alter table map_assets
    add column asset_type varchar(32) not null default 'RASTER',
    add column source_type varchar(32) not null default 'MANUAL_UPLOAD',
    add column source_job_id bigint,
    add column source_sheet_id bigint,
    add column version_no integer not null default 1,
    add column is_active boolean not null default true,
    add column bounds_json jsonb not null default '{}'::jsonb,
    add column render_url varchar(500),
    add column checksum_sha256 varchar(64);

create index idx_map_assets_floor_active on map_assets(floor_id, is_active, version_no desc);

create table cad_import_jobs (
    id bigserial primary key,
    job_no varchar(64) not null unique,
    building_id bigint not null references buildings(id) on delete cascade,
    original_file_name varchar(255) not null,
    source_file_url varchar(500) not null,
    file_size bigint not null,
    checksum_sha256 varchar(64) not null,
    dxf_version varchar(32),
    drawing_scope varchar(32) not null default 'BUILDING_MULTI_FLOOR',
    status varchar(32) not null,
    progress integer not null default 0,
    summary_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    uploaded_by varchar(128) not null,
    reviewed_by varchar(128),
    reviewed_at timestamp,
    published_by varchar(128),
    published_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_import_jobs_status check (status in (
        'UPLOADING', 'UPLOADED', 'PARSING', 'NEEDS_REVIEW',
        'READY_TO_PUBLISH', 'PUBLISHING', 'PUBLISHED', 'FAILED', 'CANCELLED'
    )),
    constraint ck_cad_import_jobs_progress check (progress between 0 and 100)
);
create index idx_cad_import_jobs_building_time on cad_import_jobs(building_id, created_at desc);
create index idx_cad_import_jobs_status on cad_import_jobs(status, created_at desc);

create table cad_import_layers (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    layer_name varchar(255) not null,
    entity_count integer not null default 0,
    entity_types_json jsonb not null default '{}'::jsonb,
    visible boolean not null default true,
    selected boolean not null default true,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, layer_name)
);

create table cad_import_sheets (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    sheet_key varchar(128) not null,
    sheet_title varchar(255),
    floor_label varchar(64),
    professional_type varchar(32) not null default 'UNKNOWN',
    bounds_json jsonb not null default '{}'::jsonb,
    preview_url varchar(500),
    entity_count integer not null default 0,
    selected boolean not null default true,
    primary_floor_plan boolean not null default false,
    confidence numeric(6,4) not null default 0,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, sheet_key)
);
create index idx_cad_import_sheets_job on cad_import_sheets(job_id, id);

create table cad_floor_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_key varchar(64) not null,
    detected_label varchar(64),
    proposed_name varchar(128) not null,
    proposed_floor_no integer,
    floor_type varchar(32) not null default 'STANDARD',
    display_order integer not null default 0,
    action varchar(16) not null default 'CREATE',
    target_floor_id bigint references floors(id) on delete set null,
    primary_sheet_id bigint references cad_import_sheets(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, floor_key),
    constraint ck_cad_floor_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP'))
);
create index idx_cad_floor_candidates_job on cad_floor_candidates(job_id, display_order, id);

create table cad_room_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_candidate_id bigint not null references cad_floor_candidates(id) on delete cascade,
    source_entity_handle varchar(128),
    source_text varchar(255) not null,
    proposed_code varchar(64) not null,
    proposed_name varchar(128) not null,
    proposed_room_type varchar(32) not null default 'NORMAL',
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    action varchar(16) not null default 'CREATE',
    target_room_id bigint references rooms(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_room_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP')),
    constraint ck_cad_room_candidate_type check (proposed_room_type in ('NORMAL', 'WIRING'))
);
create index idx_cad_room_candidates_floor on cad_room_candidates(floor_candidate_id, id);

create table cad_info_point_candidates (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    floor_candidate_id bigint not null references cad_floor_candidates(id) on delete cascade,
    room_candidate_id bigint references cad_room_candidates(id) on delete set null,
    source_entity_handle varchar(128),
    cad_local_id varchar(128),
    proposed_code varchar(64) not null,
    service_type varchar(32) not null default 'OTHER',
    x_percent numeric(8,4),
    y_percent numeric(8,4),
    action varchar(16) not null default 'CREATE',
    target_info_point_id bigint references info_points(id) on delete set null,
    selected boolean not null default true,
    confidence numeric(6,4) not null default 0,
    issue_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_info_point_candidate_action check (action in ('CREATE', 'MATCH', 'SKIP')),
    constraint ck_cad_info_point_candidate_service check (service_type in (
        'DATA', 'VOICE', 'ACCESS_CONTROL', 'SURVEILLANCE', 'AP', 'PRINTER', 'OTHER'
    ))
);
create index idx_cad_info_point_candidates_floor on cad_info_point_candidates(floor_candidate_id, id);
create index idx_cad_info_point_candidates_job on cad_info_point_candidates(job_id, id);

create table cad_symbol_mappings (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    source_pattern varchar(128) not null,
    service_type varchar(32) not null,
    enabled boolean not null default true,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(job_id, source_pattern)
);

create table cad_publish_batches (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    batch_no varchar(64) not null unique,
    status varchar(32) not null,
    result_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    published_by varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_publish_batch_status check (status in ('PUBLISHING', 'PUBLISHED', 'FAILED'))
);

create table cad_entity_bindings (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    candidate_type varchar(32) not null,
    candidate_id bigint not null,
    target_type varchar(32) not null,
    target_id bigint not null,
    source_entity_handle varchar(128),
    created_at timestamp not null default now(),
    unique(job_id, candidate_type, candidate_id)
);
create index idx_cad_entity_bindings_target on cad_entity_bindings(target_type, target_id);

alter table map_assets
    add constraint fk_map_assets_source_job
        foreign key (source_job_id) references cad_import_jobs(id) on delete set null,
    add constraint fk_map_assets_source_sheet
        foreign key (source_sheet_id) references cad_import_sheets(id) on delete set null,
    add constraint ck_map_assets_asset_type check (asset_type in ('RASTER', 'CAD_SVG', 'CAD_RASTER')),
    add constraint ck_map_assets_source_type check (source_type in ('MANUAL_UPLOAD', 'CAD_IMPORT'));
