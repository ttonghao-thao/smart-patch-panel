alter table device_models add column if not exists panel_layout varchar(64);

alter table device_model_ports add column if not exists indicator_x_percent numeric(8,4);
alter table device_model_ports add column if not exists indicator_y_percent numeric(8,4);
alter table device_model_ports add column if not exists indicator_size_percent numeric(8,4);
alter table device_model_ports add column if not exists visual_role varchar(32) not null default 'PORT';

do $$
declare
    ruijie_id bigint;
    dtu_model_id bigint;
    switch_model_id bigint;
    patch_model_id bigint;
begin
    insert into device_brands(name, remark)
    values ('Ruijie', '系统内置样张品牌')
    on conflict (name) do update set remark = excluded.remark, updated_at = now()
    returning id into ruijie_id;

    select id into dtu_model_id from device_models where name = 'RG-DTU2404 DTU管理单元' order by id limit 1;
    if dtu_model_id is null then
        insert into device_models(brand_id, name, device_category, panel_image_url, port_count, u_height, panel_layout, remark)
        values (ruijie_id, 'RG-DTU2404 DTU管理单元', 'DTU', '/device-panels/dtu.png', 4, 1, 'DTU_RACK_1U', '系统内置 DTU 样张模板')
        returning id into dtu_model_id;
    end if;
    update device_models
    set brand_id = ruijie_id,
        device_category = 'DTU',
        panel_image_url = '/device-panels/dtu.png',
        port_count = 4,
        u_height = 1,
        panel_layout = 'DTU_RACK_1U',
        updated_at = now()
    where id = dtu_model_id;

    select id into switch_model_id from device_models where name = 'RG-S5120-24GT4XS-P-E 交换机' order by id limit 1;
    if switch_model_id is null then
        insert into device_models(brand_id, name, device_category, panel_image_url, port_count, u_height, panel_layout, remark)
        values (ruijie_id, 'RG-S5120-24GT4XS-P-E 交换机', 'SWITCH', '/device-panels/switch.png', 28, 1, 'SWITCH_24_4', '系统内置交换机样张模板')
        returning id into switch_model_id;
    end if;
    update device_models
    set brand_id = ruijie_id,
        device_category = 'SWITCH',
        panel_image_url = '/device-panels/switch.png',
        port_count = 28,
        u_height = 1,
        panel_layout = 'SWITCH_24_4',
        updated_at = now()
    where id = switch_model_id;

    select id into patch_model_id from device_models where name = 'RG-PP2424 智能电子配线架' order by id limit 1;
    if patch_model_id is null then
        insert into device_models(brand_id, name, device_category, panel_image_url, port_count, u_height, panel_layout, remark)
        values (ruijie_id, 'RG-PP2424 智能电子配线架', 'ELECTRONIC_PATCH_PANEL', '/device-panels/panel.png', 24, 1, 'ELECTRONIC_PATCH_24', '系统内置电子配线架样张模板')
        returning id into patch_model_id;
    end if;
    update device_models
    set brand_id = ruijie_id,
        device_category = 'ELECTRONIC_PATCH_PANEL',
        panel_image_url = '/device-panels/panel.png',
        port_count = 24,
        u_height = 1,
        panel_layout = 'ELECTRONIC_PATCH_24',
        updated_at = now()
    where id = patch_model_id;

    delete from device_model_ports where model_id in (dtu_model_id, switch_model_id, patch_model_id);

    insert into device_model_ports(model_id, port_name, port_type, port_order, row_no, col_no, x_percent, y_percent, width_percent, height_percent, indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role)
    values
    (dtu_model_id, 'ETH0', 'RJ45', 1, 1, 1, 26.7000, 61.0000, 4.4000, 16.0000, 26.1000, 52.5000, 1.2000, 'PORT'),
    (dtu_model_id, 'ETH1', 'RJ45', 2, 1, 2, 31.0000, 61.0000, 4.4000, 16.0000, 31.7000, 52.5000, 1.2000, 'PORT'),
    (dtu_model_id, 'CONSOLE', 'RJ45', 3, 1, 3, 37.1000, 61.0000, 4.4000, 16.0000, 38.0000, 52.5000, 1.2000, 'PORT'),
    (dtu_model_id, 'USB', 'USB', 4, 1, 4, 43.0000, 60.4000, 2.5000, 16.5000, null, null, null, 'PORT');

    insert into device_model_ports(model_id, port_name, port_type, port_order, row_no, col_no, x_percent, y_percent, width_percent, height_percent, indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role)
    select switch_model_id,
           'GE' || series.index,
           'RJ45',
           series.index,
           case when series.index <= 12 then 1 else 2 end,
           case when series.index <= 12 then series.index else series.index - 12 end,
           round((21.7 + ((case when series.index <= 12 then series.index else series.index - 12 end) - 1) * 5.03)::numeric, 4),
           case when series.index <= 12 then 47.6000 else 62.4000 end,
           3.8000,
           10.4000,
           round((21.7 + ((case when series.index <= 12 then series.index else series.index - 12 end) - 1) * 5.03)::numeric, 4),
           case when series.index <= 12 then 41.7000 else 56.5000 end,
           1.3000,
           'PORT'
    from generate_series(1, 24) as series(index);

    insert into device_model_ports(model_id, port_name, port_type, port_order, row_no, col_no, x_percent, y_percent, width_percent, height_percent, indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role)
    values
    (switch_model_id, 'SFP25', 'SFP+', 25, 1, 13, 77.0000, 47.6000, 4.2000, 13.0000, 77.0000, 40.6000, 1.3000, 'PORT'),
    (switch_model_id, 'SFP26', 'SFP+', 26, 1, 14, 82.6000, 47.6000, 4.2000, 13.0000, 82.6000, 40.6000, 1.3000, 'PORT'),
    (switch_model_id, 'SFP27', 'SFP+', 27, 2, 13, 77.0000, 63.0000, 4.2000, 13.0000, 77.0000, 56.0000, 1.3000, 'PORT'),
    (switch_model_id, 'SFP28', 'SFP+', 28, 2, 14, 82.6000, 63.0000, 4.2000, 13.0000, 82.6000, 56.0000, 1.3000, 'PORT');

    insert into device_model_ports(model_id, port_name, port_type, port_order, row_no, col_no, x_percent, y_percent, width_percent, height_percent, indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role)
    select patch_model_id,
           'P' || series.index,
           'RJ45',
           series.index,
           1,
           series.index,
           round((15.2 + (series.index - 1) * 3.74)::numeric, 4),
           55.3000,
           2.9500,
           11.2000,
           round((15.2 + (series.index - 1) * 3.74)::numeric, 4),
           43.6000,
           1.3500,
           'PORT'
    from generate_series(1, 24) as series(index);
end $$;
