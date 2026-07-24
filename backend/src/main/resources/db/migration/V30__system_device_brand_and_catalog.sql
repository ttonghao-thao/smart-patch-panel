alter table device_brands add column if not exists code varchar(64);

update device_brands
set name = case when btrim(name) = '' then '品牌-' || id else btrim(name) end;

with ranked as (
    select id, row_number() over (partition by lower(name) order by id) as duplicate_no
    from device_brands
)
update device_brands brand
set name = left(brand.name, 96) || '-DUP-' || brand.id
from ranked
where ranked.id = brand.id
  and ranked.duplicate_no > 1;

update device_brands
set code = 'BRAND-' || lpad(id::text, 6, '0')
where code is null or btrim(code) = '';

alter table device_brands alter column code set not null;
create unique index if not exists uk_device_brands_code_ci on device_brands (lower(code));
create unique index if not exists uk_device_brands_name_ci on device_brands (lower(name));
alter table device_brands drop constraint if exists ck_device_brands_code_not_blank;
alter table device_brands add constraint ck_device_brands_code_not_blank check (btrim(code) <> '');
alter table device_brands drop constraint if exists ck_device_brands_name_not_blank;
alter table device_brands add constraint ck_device_brands_name_not_blank check (btrim(name) <> '');

update device_models
set name = case when btrim(name) = '' then '设备型号-' || id else btrim(name) end,
    model_code = case
        when model_code is null or btrim(model_code) = '' then 'MODEL-' || lpad(id::text, 6, '0')
        else upper(btrim(model_code))
    end,
    device_category = case
        when lower(coalesce(device_category, '')) like '%dtu%' then 'DTU'
        when lower(coalesce(device_category, '')) like '%patch%'
          or coalesce(device_category, '') like '%配线架%' then 'ELECTRONIC_PATCH_PANEL'
        else 'SWITCH'
    end,
    port_count = greatest(coalesce(port_count, 0), 0),
    u_height = greatest(coalesce(u_height, 1), 1);

with ranked as (
    select id, row_number() over (partition by lower(name) order by id) as duplicate_no
    from device_models
)
update device_models model
set name = left(model.name, 96) || '-DUP-' || model.id
from ranked
where ranked.id = model.id
  and ranked.duplicate_no > 1;

with ranked as (
    select id, row_number() over (partition by lower(model_code) order by id) as duplicate_no
    from device_models
)
update device_models model
set model_code = left(model.model_code, 96) || '-DUP-' || model.id
from ranked
where ranked.id = model.id
  and ranked.duplicate_no > 1;

insert into device_brands(code, name, remark)
select 'BRAND-UNSPECIFIED', '未指定', '历史设备型号兼容品牌，请在设备信息管理中补充真实品牌'
where exists (select 1 from device_models where brand_id is null)
  and not exists (select 1 from device_brands where lower(name) = lower('未指定'));

update device_models model
set brand_id = brand.id
from device_brands brand
where model.brand_id is null
  and lower(brand.name) = lower('未指定');

drop index if exists uk_device_models_model_code;
create unique index if not exists uk_device_models_model_code_ci on device_models (lower(model_code));
create unique index if not exists uk_device_models_name_ci on device_models (lower(name));
alter table device_models alter column model_code set not null;
alter table device_models alter column brand_id set not null;
alter table device_models alter column device_category set not null;
alter table device_models alter column u_height set not null;
alter table device_models drop constraint if exists ck_device_models_model_code_not_blank;
alter table device_models add constraint ck_device_models_model_code_not_blank check (btrim(model_code) <> '');
alter table device_models drop constraint if exists ck_device_models_name_not_blank;
alter table device_models add constraint ck_device_models_name_not_blank check (btrim(name) <> '');
alter table device_models drop constraint if exists ck_device_models_device_category;
alter table device_models add constraint ck_device_models_device_category check (device_category in ('SWITCH', 'ELECTRONIC_PATCH_PANEL', 'DTU'));
alter table device_models drop constraint if exists ck_device_models_u_height;
alter table device_models add constraint ck_device_models_u_height check (u_height > 0);
alter table device_models drop constraint if exists ck_device_models_port_count;
alter table device_models add constraint ck_device_models_port_count check (port_count >= 0);
alter table device_models drop constraint if exists device_models_brand_id_fkey;
alter table device_models add constraint device_models_brand_id_fkey foreign key (brand_id) references device_brands(id) on delete restrict;

update mqtt_client_configs
set client_id = btrim(client_id)
where client_id is not null and btrim(client_id) <> '';

update mqtt_client_configs
set client_id = 'smart-patch-panel-nms-' || id
where client_id is null or btrim(client_id) = '';

with ranked as (
    select id, row_number() over (partition by lower(client_id) order by customer_type asc, id asc) as duplicate_no
    from mqtt_client_configs
)
update mqtt_client_configs config
set client_id = left(config.client_id, 104) || '-' || config.id
from ranked
where ranked.id = config.id
  and ranked.duplicate_no > 1;

create unique index if not exists uk_mqtt_client_configs_client_id_ci on mqtt_client_configs (lower(client_id));
alter table mqtt_client_configs drop constraint if exists ck_mqtt_client_configs_client_id_not_blank;
alter table mqtt_client_configs add constraint ck_mqtt_client_configs_client_id_not_blank check (btrim(client_id) <> '');

update app_user
set role = 'ADMIN'
where lower(username) <> 'admin'
   or role is null;

update app_user
set role = 'SUPER_ADMIN'
where lower(username) = 'admin';

create unique index if not exists uk_app_user_single_super_admin on app_user (role) where role = 'SUPER_ADMIN';
alter table app_user drop constraint if exists ck_app_user_role;
alter table app_user add constraint ck_app_user_role check (role in ('SUPER_ADMIN', 'ADMIN'));
alter table app_user drop constraint if exists ck_app_user_super_admin_identity;
alter table app_user add constraint ck_app_user_super_admin_identity check (role <> 'SUPER_ADMIN' or lower(username) = 'admin');
