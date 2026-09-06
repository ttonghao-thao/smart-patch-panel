-- Passive rack assets have no ports. Only model master data is seeded.
alter table device_models drop constraint ck_device_models_device_category;
alter table device_models add constraint ck_device_models_device_category
    check (device_category in ('SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU', 'CABLE_MANAGER'));
alter table device_models add constraint ck_device_models_cable_manager_ports
    check (device_category <> 'CABLE_MANAGER' or port_count = 0);

do $$
begin
    if exists (select 1 from device_models where lower(model_code) = lower('CABLE-1U')) then
        raise exception 'Cannot create system default CABLE-1U because the model code is already used';
    end if;
end $$;

insert into device_models (
    brand_id, model_code, device_category, panel_image_url, panel_layout,
    port_count, u_height, system_default, standard_width, standard_height,
    configuration_status, version, configured_at, remark
)
select id, 'CABLE-1U', 'CABLE_MANAGER', '/device-panels/CABLE-1U.png', 'CABLE_MANAGER',
       0, 1, true, 1000, 120, 'READY', 0, now(), '系统默认1U理线架型号，仅用于机柜占位，无端口'
from device_brands where code = 'SYSTEM_DEFAULT';
