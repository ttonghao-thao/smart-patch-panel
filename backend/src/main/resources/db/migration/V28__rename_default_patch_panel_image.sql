update device_models
set panel_image_url = '/device-panels/panel.png',
    updated_at = now()
where panel_image_url = '/device-panels/electronic-patch-panel.png';

update device_models
set panel_image_url = '/device-panels/panel.png',
    updated_at = now()
where model_code = 'panel-x'
  and (panel_image_url is null or trim(panel_image_url) = '');
