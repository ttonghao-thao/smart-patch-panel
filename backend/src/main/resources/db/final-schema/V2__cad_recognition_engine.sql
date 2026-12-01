-- Preserve V1 tasks, review drafts, SVGs and published business data.
alter table cad_import_jobs drop constraint ck_cad_import_jobs_status;
alter table cad_import_jobs add constraint ck_cad_import_jobs_status check (status in (
    'UPLOADING', 'UPLOADED', 'QUEUED', 'PARSING', 'NEEDS_REVIEW', 'READY_TO_PUBLISH',
    'PUBLISHING', 'PUBLISHED', 'FAILED', 'CANCELLED'
));
alter table cad_import_jobs add column source_format varchar(16);
alter table cad_import_jobs add column v2_result_token uuid;
update cad_import_jobs set status = 'FAILED', error_message = '升级前解析已中断，请使用 CAD V2 重新识别',
    updated_at = now() where status = 'PARSING';

create table cad_parse_runs (
    id bigserial primary key,
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    parse_token uuid not null unique,
    status varchar(16) not null check (status in ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    previous_status varchar(32) not null,
    snapshot jsonb not null,
    stage jsonb not null default '{}'::jsonb,
    report jsonb not null default '{}'::jsonb,
    cancel_requested boolean not null default false,
    error_message varchar(2000),
    queued_at timestamptz not null default clock_timestamp(),
    started_at timestamptz,
    heartbeat_at timestamptz,
    finished_at timestamptz
);
create unique index uk_cad_parse_runs_single_running on cad_parse_runs ((true)) where status = 'RUNNING';
create unique index uk_cad_parse_runs_active_job on cad_parse_runs (job_id) where status in ('QUEUED', 'RUNNING');
create index idx_cad_parse_runs_fifo on cad_parse_runs (queued_at, id) where status = 'QUEUED';

alter table cad_import_layers add column category varchar(32) not null default 'UNKNOWN';
alter table cad_import_layers add column classification_evidence varchar(32);
alter table cad_import_sheets add column layout_name varchar(255);
alter table cad_import_sheets add column plan_sheet boolean not null default true;
alter table cad_import_sheets add column recognition_metadata jsonb not null default '{}'::jsonb;
alter table cad_import_sheets add column registration_json jsonb;
alter table cad_import_sheets add column geometry_file varchar(64);
alter table cad_room_candidates add column engine_key varchar(128);
alter table cad_room_candidates add column floor_x double precision;
alter table cad_room_candidates add column floor_y double precision;
alter table cad_room_candidates add column transform_version integer;
alter table cad_info_point_candidates add column engine_key varchar(128);
alter table cad_info_point_candidates add column floor_x double precision;
alter table cad_info_point_candidates add column floor_y double precision;
alter table cad_info_point_candidates add column transform_version integer;
alter table cad_info_point_candidates add column symbol_key varchar(128);

create table cad_symbol_templates (
    id bigserial primary key,
    building_id bigint references buildings(id) on delete cascade,
    version integer not null default 1 check (version > 0),
    template_name varchar(128) not null,
    source_kind varchar(20) not null check (source_kind in ('LEGEND', 'SELECTION', 'MANUAL', 'HISTORICAL')),
    definition jsonb not null,
    active boolean not null default true,
    updated_by varchar(128) not null,
    updated_at timestamptz not null default now()
);
create index idx_cad_symbol_templates_scope on cad_symbol_templates(building_id, id) where active;

create table cad_layer_profiles (
    id bigserial primary key,
    building_id bigint references buildings(id) on delete cascade,
    version integer not null default 1 check (version > 0),
    profile_name varchar(128) not null,
    definition jsonb not null,
    updated_by varchar(128) not null,
    updated_at timestamptz not null default now()
);
create index idx_cad_layer_profiles_scope on cad_layer_profiles(building_id, id);

create table cad_symbol_instances (
    id bigserial primary key,
    sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    symbol_key varchar(128) not null,
    payload jsonb not null,
    unique(sheet_id, symbol_key)
);

create table cad_room_geometries (
    room_candidate_id bigint primary key references cad_room_candidates(id) on delete cascade,
    space_type varchar(32) not null,
    source_geometry jsonb,
    geometry jsonb,
    coordinate_sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    transform_version integer not null default 1
);

create table cad_candidate_evidence (
    job_id bigint not null references cad_import_jobs(id) on delete cascade,
    candidate_type varchar(32) not null check (candidate_type in ('ROOM', 'POINT')),
    candidate_id bigint not null,
    confidence_level varchar(16) not null check (confidence_level in ('HIGH', 'MEDIUM', 'LOW', 'UNKNOWN')),
    evidence jsonb not null,
    primary key (job_id, candidate_type, candidate_id)
);

create table cad_unknown_symbol_groups (
    id bigserial primary key,
    run_id bigint not null references cad_parse_runs(id) on delete cascade,
    group_key varchar(128) not null,
    payload jsonb not null,
    unique(run_id, group_key)
);

create table cad_recognition_issues (
    id bigserial primary key,
    run_id bigint not null references cad_parse_runs(id) on delete cascade,
    payload jsonb not null
);
create index idx_cad_recognition_issues_run on cad_recognition_issues(run_id, id);

create table cad_cabinet_candidates (
    id bigserial primary key,
    sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    engine_key varchar(128) not null,
    payload jsonb not null,
    decision jsonb,
    unique(sheet_id, engine_key)
);

create table cad_device_candidates (
    id bigserial primary key,
    sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    engine_key varchar(128) not null,
    payload jsonb not null,
    decision jsonb,
    unique(sheet_id, engine_key)
);

create table cad_route_candidates (
    id bigserial primary key,
    sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    engine_key varchar(128) not null,
    payload jsonb not null,
    decision jsonb,
    unique(sheet_id, engine_key)
);

create table cad_topology_candidates (
    id bigserial primary key,
    sheet_id bigint not null references cad_import_sheets(id) on delete cascade,
    engine_key varchar(128) not null,
    payload jsonb not null,
    decision jsonb,
    unique(sheet_id, engine_key)
);

-- A floor can have several independently published CAD drawings and geometric layers.
create table cad_floor_plan_features (
    id bigserial primary key,
    floor_id bigint not null references floors(id) on delete cascade,
    job_id bigint not null references cad_import_jobs(id) on delete restrict,
    sheet_id bigint references cad_import_sheets(id) on delete set null,
    feature_type varchar(32) not null,
    candidate_id bigint not null,
    target_id bigint,
    payload jsonb not null,
    unique(job_id, feature_type, candidate_id)
);
create index idx_cad_floor_plan_features_floor on cad_floor_plan_features(floor_id, id);
