alter table app_user add column menu_paths text not null default '';
update app_user set role = 'ADMIN' where role = 'OPERATOR';
update app_user set menu_paths = '/screen,/workbench/dtu-monitor,/building-workbench,/cad-imports,/racks,/devices,/ports,/info-points,/nms/topology,/service/commands,/phase2/reports,/system/config,/system/basic-data,/system/device-info,/system/firmware-upgrade,/system/help'
where role <> 'SUPER_ADMIN';
alter table app_user drop constraint ck_app_user_role;
alter table app_user add constraint ck_app_user_role check (
    (username = 'admin' and role = 'SUPER_ADMIN' and active)
    or (lower(trim(username)) <> 'admin' and role in ('ADMIN','VIEWER'))
);
