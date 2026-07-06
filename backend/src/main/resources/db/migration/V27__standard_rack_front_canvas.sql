alter table device_models
    alter column standard_width set default 1000,
    alter column standard_height set default 120;

update device_models
set standard_width = 1000,
    standard_height = 120,
    updated_at = now()
where panel_image_url is not null;
