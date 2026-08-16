update device_models
set panel_image_url = case device_category
        when 'DTU' then '/device-panels/DTU-1U.png'
        when 'ELECTRONIC_PATCH_PANEL' then '/device-panels/PANEL-1U-24.png'
        when 'SWITCH' then '/device-panels/SWITCH-1U-24.png'
        else panel_image_url
    end,
    standard_width = 1000,
    standard_height = 120,
    updated_at = now()
where system_default = true
  and u_height = 1
  and panel_image_url in (
      '/device-panels/dtu.png',
      '/device-panels/panel.png',
      '/device-panels/switch.png'
  );

do $$
begin
    if exists (
        select 1
        from device_models model
        where lower(model.model_code) = lower('SW-2U')
          and not (
              model.system_default = true
              and model.device_category = 'SWITCH'
              and model.u_height = 2
          )
    ) then
        raise exception 'Cannot create system default SW-2U because the model code is already used';
    end if;
end $$;

insert into device_models(
    brand_id, model_code, device_category, panel_image_url, panel_layout,
    port_count, u_height, system_default, standard_width, standard_height,
    configuration_status, version, configured_at, remark
)
select brand.id, 'SW-2U', 'SWITCH', '/device-panels/SWITCH-2U-48.png', 'SWITCH_48_2U',
       48, 2, true, 1000, 240, 'READY', 0, now(), '系统默认2U 48口交换机型号'
from device_brands brand
where brand.code = 'SYSTEM_DEFAULT'
  and not exists (
      select 1 from device_models model where lower(model.model_code) = lower('SW-2U')
  );

insert into device_model_ports(
    model_id, port_name, port_type, port_order, row_no, col_no,
    x_percent, y_percent, width_percent, height_percent,
    original_width, original_height, x_px, y_px, width_px, height_px,
    x_ratio, y_ratio, width_ratio, height_ratio,
    visual_role, status
)
select model.id,
       series.port_order::text,
       'RJ45',
       series.port_order,
       case when series.port_order <= 24 then 1 else 2 end,
       case when series.port_order <= 24 then series.port_order else series.port_order - 24 end,
       3.8000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 3.6500,
       case when series.port_order <= 24 then 28.3000 else 76.7000 end,
       2.9000,
       18.3000,
       1000,
       240,
       23.5000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 36.5000,
       case when series.port_order <= 24 then 45.9600 else 162.1200 end,
       29.0000,
       43.9200,
       0.02350000 + ((case when series.port_order <= 24 then series.port_order else series.port_order - 24 end) - 1) * 0.03650000,
       case when series.port_order <= 24 then 0.19150000 else 0.67550000 end,
       0.02900000,
       0.18300000,
       'PORT',
       'TEMPLATE'
from device_models model
cross join generate_series(1, 48) as series(port_order)
where model.model_code = 'SW-2U'
  and model.system_default = true
  and not exists (
      select 1
      from device_model_ports port
      where port.model_id = model.id
        and port.port_order = series.port_order
        and port.visual_role = 'PORT'
  );
