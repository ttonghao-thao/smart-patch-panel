-- 设备型号只保存型号属性；设备名称和设备编号属于机柜内的设备实例。
update devices device
set model = model.model_code
from device_models model
where model.id = device.model_id;

update devices
set name = left(coalesce(nullif(btrim(name), ''), nullif(btrim(device_alias), ''), '设备-' || id), 32),
    asset_no = left(coalesce(nullif(btrim(asset_no), ''), nullif(btrim(serial_no), ''), 'DEVICE-' || lpad(id::text, 6, '0')), 32);

alter table devices alter column name type varchar(32) using left(name, 32);
alter table devices alter column asset_no type varchar(32) using left(asset_no, 32);
alter table devices alter column asset_no set not null;
alter table devices drop constraint if exists ck_devices_name_not_blank;
alter table devices add constraint ck_devices_name_not_blank check (btrim(name) <> '');
alter table devices drop constraint if exists ck_devices_asset_no_not_blank;
alter table devices add constraint ck_devices_asset_no_not_blank check (btrim(asset_no) <> '');

drop index if exists uk_device_models_name_ci;
alter table device_models drop constraint if exists ck_device_models_name_not_blank;
alter table device_models drop column if exists name;

alter table ports add column if not exists model_port_id bigint references device_model_ports(id) on delete set null;

-- 优先按端口名称及同名序号一对一关联历史实例端口。
with named_instance_ports as (
    select port.id,
           port.device_id,
           device.model_id,
           upper(btrim(port.name)) as normalized_name,
           row_number() over (
               partition by port.device_id, upper(btrim(port.name))
               order by port.id
           ) as name_sequence
    from ports port
    join devices device on device.id = port.device_id
    where port.model_port_id is null
      and device.model_id is not null
),
named_template_ports as (
    select template.id,
           template.model_id,
           upper(btrim(template.port_name)) as normalized_name,
           row_number() over (
               partition by template.model_id, upper(btrim(template.port_name))
               order by template.row_no, template.port_order, template.id
           ) as name_sequence
    from device_model_ports template
)
update ports port
set model_port_id = template.id
from named_instance_ports instance
join named_template_ports template
  on template.model_id = instance.model_id
 and template.normalized_name = instance.normalized_name
 and template.name_sequence = instance.name_sequence
where port.id = instance.id;

-- 名称无法关联的历史数据按设备端口与型号端口的稳定顺序补齐一次。
with instance_ports as (
    select port.id,
           port.device_id,
           device.model_id,
           row_number() over (partition by port.device_id order by port.id) as sequence_no
    from ports port
    join devices device on device.id = port.device_id
    where port.model_port_id is null
      and device.model_id is not null
),
template_ports as (
    select template.id,
           device.id as device_id,
           row_number() over (partition by device.id order by template.row_no, template.port_order, template.id) as sequence_no
    from device_model_ports template
    join devices device on device.model_id = template.model_id
    where not exists (
        select 1
        from ports occupied
        where occupied.device_id = device.id
          and occupied.model_port_id = template.id
    )
)
update ports port
set model_port_id = template.id
from instance_ports instance
join template_ports template
  on template.device_id = instance.device_id
 and template.sequence_no = instance.sequence_no
where port.id = instance.id
  and port.device_id = template.device_id;

create unique index if not exists uk_ports_device_model_port
    on ports(device_id, model_port_id)
    where model_port_id is not null;
create index if not exists idx_ports_model_port_id on ports(model_port_id);
