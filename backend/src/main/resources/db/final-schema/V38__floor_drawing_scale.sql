-- Scale belongs to the published image version. Recalibration must not mutate the import.
alter table map_assets add column scale_json jsonb not null default '{}'::jsonb;

update map_assets m
set scale_json = jsonb_strip_nulls(jsonb_build_object(
    'originalUnit', j.summary_json->>'units', 'layout', s.layout_name,
    'calibration', s.recognition_metadata->'calibration'))
from cad_import_sheets s join cad_import_jobs j on j.id=s.job_id
where m.source_type='CAD_IMPORT' and m.source_job_id=j.id and m.source_sheet_id=s.id;
