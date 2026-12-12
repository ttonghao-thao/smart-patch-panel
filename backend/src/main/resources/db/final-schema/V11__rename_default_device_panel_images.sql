with front_images(device_category, u_height, old_file, new_file) as (
    values
        ('CABLE_MANAGER', 1, 'CABLE-1U.png', 'default-cable-1u-front.png'),
        ('DTU', 1, 'DTU-1U.png', 'default-dtu-1u-front.png'),
        ('DTU', 1, 'dtu.png', 'default-dtu-1u-front.png'),
        ('ELECTRONIC_PATCH_PANEL', 1, 'PANEL-1U-24.png', 'default-panel-1u-24-front.png'),
        ('ELECTRONIC_PATCH_PANEL', 1, 'panel.png', 'default-panel-1u-24-front.png'),
        ('SWITCH', 1, 'SWITCH-1U-24.png', 'default-sw-1u-24-front.png'),
        ('SWITCH', 1, 'switch.png', 'default-sw-1u-24-front.png'),
        ('SWITCH', 2, 'SWITCH-2U-48.png', 'default-sw-2u-48-front.png')
),
rear_images(device_category, old_file, new_file) as (
    values
        ('CABLE_MANAGER', 'panel-rear.png', 'default-cable-1u-rear.png'),
        ('DTU', 'dtu.rear.png', 'default-dtu-1u-rear.png'),
        ('ELECTRONIC_PATCH_PANEL', 'panel-rear.png', 'default-panel-1u-24-rear.png'),
        ('SWITCH', 's-default-rear.png', 'default-sw-1u-24-rear.png'),
        ('SWITCH', 's-default-rear-48.png', 'default-sw-2u-48-rear.png')
),
replacements as (
    select model.id,
           '/device-panels/' || front.new_file as front_url,
           '/device-panels/' || case
               when rear.old_file = 's-default-rear.png' and model.u_height = 2 then 'default-sw-2u-48-rear.png'
               else rear.new_file
           end as rear_url
    from device_models model
    left join front_images front on front.device_category = model.device_category
        and front.u_height = model.u_height and model.panel_image_url = '/device-panels/' || front.old_file
    left join rear_images rear on rear.device_category = model.device_category
        and model.panel_rear_image_url = '/device-panels/' || rear.old_file
    where front.new_file is not null or rear.new_file is not null
)
update device_models model
set panel_image_url = coalesce(replacements.front_url, model.panel_image_url),
    panel_rear_image_url = coalesce(replacements.rear_url, model.panel_rear_image_url),
    version = model.version + 1,
    updated_at = now()
from replacements
where model.id = replacements.id;
