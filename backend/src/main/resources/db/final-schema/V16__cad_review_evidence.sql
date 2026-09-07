alter table cad_import_jobs add column parse_token varchar(36), add column review_version bigint not null default 0;
alter table cad_import_jobs add column manual_regions jsonb not null default '[]'::jsonb;
alter table cad_room_candidates
    add column source_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column source_x numeric, add column source_y numeric,
    add column confirmed boolean not null default false,
    add column coordinate_sheet_id bigint references cad_import_sheets(id) on delete set null;
alter table cad_info_point_candidates
    add column source_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column source_x numeric, add column source_y numeric,
    add column confirmed boolean not null default false,
    add column coordinate_sheet_id bigint references cad_import_sheets(id) on delete set null,
    add column merged_into_id bigint references cad_info_point_candidates(id) on delete set null;
-- Existing review jobs must explicitly confirm spatial evidence after upgrading.
update cad_import_jobs set status = 'NEEDS_REVIEW' where status = 'READY_TO_PUBLISH';
alter table cad_room_candidates alter column source_entity_handle type text;
alter table cad_info_point_candidates alter column source_entity_handle type text;
alter table cad_entity_bindings alter column source_entity_handle type text;
