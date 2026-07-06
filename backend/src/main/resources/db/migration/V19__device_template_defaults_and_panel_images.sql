alter table device_models
    add column if not exists model_code varchar(128),
    add column if not exists system_default boolean not null default false,
    add column if not exists standard_width integer not null default 2172,
    add column if not exists standard_height integer not null default 724;

create unique index if not exists uk_device_models_model_code
    on device_models(model_code)
    where model_code is not null and trim(model_code) <> '';

do $$
declare
    system_brand_id bigint;
begin
    insert into device_brands(name, remark)
    values ('系统默认', '系统内置默认设备样张品牌')
    on conflict (name) do update set remark = excluded.remark, updated_at = now()
    returning id into system_brand_id;

    update device_models
    set brand_id = system_brand_id,
        model_code = 'ws-0',
        name = '默认DTU',
        device_category = 'DTU',
        panel_image_url = '/device-panels/dtu.png',
        port_count = 4,
        u_height = 1,
        panel_layout = 'DTU_RACK_1U',
        system_default = true,
        standard_width = 2172,
        standard_height = 724,
        updated_at = now()
    where id = coalesce(
        (select id from device_models where model_code = 'ws-0' order by id limit 1),
        (select id from device_models where panel_layout = 'DTU_RACK_1U' or name in ('RG-DTU2404 DTU管理单元', '默认DTU') order by id limit 1)
    );

    if not exists (select 1 from device_models where model_code = 'ws-0') then
        insert into device_models(brand_id, model_code, name, device_category, panel_image_url, port_count, u_height, panel_layout, system_default, standard_width, standard_height, remark)
        values (system_brand_id, 'ws-0', '默认DTU', 'DTU', '/device-panels/dtu.png', 4, 1, 'DTU_RACK_1U', true, 2172, 724, '系统默认 DTU 样张模板');
    end if;

    update device_models
    set brand_id = system_brand_id,
        model_code = 'panel-x',
        name = '默认配线架',
        device_category = 'ELECTRONIC_PATCH_PANEL',
        panel_image_url = '/device-panels/panel.png',
        port_count = 24,
        u_height = 1,
        panel_layout = 'ELECTRONIC_PATCH_24',
        system_default = true,
        standard_width = 2172,
        standard_height = 724,
        updated_at = now()
    where id = coalesce(
        (select id from device_models where model_code = 'panel-x' order by id limit 1),
        (select id from device_models where panel_layout = 'ELECTRONIC_PATCH_24' or name in ('RG-PP2424 智能电子配线架', '默认配线架') order by id limit 1)
    );

    if not exists (select 1 from device_models where model_code = 'panel-x') then
        insert into device_models(brand_id, model_code, name, device_category, panel_image_url, port_count, u_height, panel_layout, system_default, standard_width, standard_height, remark)
        values (system_brand_id, 'panel-x', '默认配线架', 'ELECTRONIC_PATCH_PANEL', '/device-panels/panel.png', 24, 1, 'ELECTRONIC_PATCH_24', true, 2172, 724, '系统默认配线架样张模板');
    end if;

    update device_models
    set brand_id = system_brand_id,
        model_code = 'switch-s',
        name = '默认交换机',
        device_category = 'SWITCH',
        panel_image_url = '/device-panels/switch.png',
        port_count = 28,
        u_height = 1,
        panel_layout = 'SWITCH_24_4',
        system_default = true,
        standard_width = 2172,
        standard_height = 724,
        updated_at = now()
    where id = coalesce(
        (select id from device_models where model_code = 'switch-s' order by id limit 1),
        (select id from device_models where panel_layout = 'SWITCH_24_4' or name in ('RG-S5120-24GT4XS-P-E 交换机', '默认交换机') order by id limit 1)
    );

    if not exists (select 1 from device_models where model_code = 'switch-s') then
        insert into device_models(brand_id, model_code, name, device_category, panel_image_url, port_count, u_height, panel_layout, system_default, standard_width, standard_height, remark)
        values (system_brand_id, 'switch-s', '默认交换机', 'SWITCH', '/device-panels/switch.png', 28, 1, 'SWITCH_24_4', true, 2172, 724, '系统默认交换机样张模板');
    end if;
end $$;
