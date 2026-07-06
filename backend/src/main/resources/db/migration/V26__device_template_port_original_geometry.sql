alter table device_model_ports add column if not exists original_width integer not null default 2172;
alter table device_model_ports add column if not exists original_height integer not null default 724;
alter table device_model_ports add column if not exists x_px numeric(12,2);
alter table device_model_ports add column if not exists y_px numeric(12,2);
alter table device_model_ports add column if not exists width_px numeric(12,2);
alter table device_model_ports add column if not exists height_px numeric(12,2);
alter table device_model_ports add column if not exists x_ratio numeric(12,8);
alter table device_model_ports add column if not exists y_ratio numeric(12,8);
alter table device_model_ports add column if not exists width_ratio numeric(12,8);
alter table device_model_ports add column if not exists height_ratio numeric(12,8);

update device_model_ports
set original_width = 2172,
    original_height = 724,
    width_px = round(coalesce(width_percent, 2.4) * 2172 / 100.0, 2),
    height_px = round(coalesce(height_percent, 18.0) * 724 / 100.0, 2),
    x_px = round(coalesce(x_percent, 50.0) * 2172 / 100.0 - coalesce(width_percent, 2.4) * 2172 / 200.0, 2),
    y_px = round(coalesce(y_percent, 50.0) * 724 / 100.0 - coalesce(height_percent, 18.0) * 724 / 200.0, 2),
    width_ratio = round(coalesce(width_percent, 2.4) / 100.0, 8),
    height_ratio = round(coalesce(height_percent, 18.0) / 100.0, 8),
    x_ratio = round((coalesce(x_percent, 50.0) / 100.0) - (coalesce(width_percent, 2.4) / 200.0), 8),
    y_ratio = round((coalesce(y_percent, 50.0) / 100.0) - (coalesce(height_percent, 18.0) / 200.0), 8)
where x_px is null
   or y_px is null
   or width_px is null
   or height_px is null
   or x_ratio is null
   or y_ratio is null
   or width_ratio is null
   or height_ratio is null;
