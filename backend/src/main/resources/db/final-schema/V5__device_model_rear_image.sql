alter table device_models add column panel_rear_image_url varchar(500);

comment on column device_models.panel_rear_image_url is
    'Optional custom rear image. Null selects the built-in image for the device category.';
