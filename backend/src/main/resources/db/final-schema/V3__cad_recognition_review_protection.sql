alter table cad_room_candidates add column review_protected boolean not null default false;
alter table cad_info_point_candidates add column review_protected boolean not null default false;

alter table cad_room_candidates add column anchor_sheet_id bigint references cad_import_sheets(id) on delete set null;
alter table cad_room_candidates add column anchor_x_percent numeric(8,4);
alter table cad_room_candidates add column anchor_y_percent numeric(8,4);
alter table cad_info_point_candidates add column anchor_sheet_id bigint references cad_import_sheets(id) on delete set null;
alter table cad_info_point_candidates add column anchor_x_percent numeric(8,4);
alter table cad_info_point_candidates add column anchor_y_percent numeric(8,4);
alter table cad_room_geometries add column anchor_sheet_id bigint references cad_import_sheets(id) on delete set null;
alter table cad_room_geometries add column anchor_geometry jsonb;

-- Older releases only recorded the last review at job level. Preserve potentially edited legacy rows.
update cad_room_candidates c set review_protected = true
from cad_import_jobs j where j.id = c.job_id
    and (j.reviewed_at is not null or c.confirmed or c.action <> 'CREATE' or not c.selected or c.engine_key is null);
update cad_info_point_candidates c set review_protected = true
from cad_import_jobs j where j.id = c.job_id
    and (j.reviewed_at is not null or c.confirmed or c.action <> 'CREATE' or not c.selected or c.engine_key is null);
