-- MQTT 同步的 DTU/配线架与手工交换机统一进入设备资产表。
alter table devices
    add column if not exists source_type varchar(16) not null default 'MANUAL',
    add column if not exists customer_id varchar(128),
    add column if not exists profile_status varchar(24) not null default 'READY';

alter table devices alter column start_u drop not null;
alter table devices alter column start_u drop default;
alter table devices alter column u_height drop not null;
alter table devices alter column u_height drop default;

alter table devices drop constraint if exists ck_devices_source_type;
alter table devices add constraint ck_devices_source_type
    check (source_type in ('MANUAL', 'MQTT'));
alter table devices drop constraint if exists ck_devices_profile_status;
alter table devices add constraint ck_devices_profile_status
    check (profile_status in ('PENDING_MODEL', 'READY'));

drop index if exists uk_devices_device_id;
create unique index if not exists uk_devices_manual_device_id
    on devices(device_id)
    where source_type = 'MANUAL';
create unique index if not exists uk_devices_mqtt_identity
    on devices(customer_id, device_type, device_id)
    where source_type = 'MQTT';
create index if not exists idx_devices_source_profile
    on devices(source_type, profile_status, device_type);

alter table dtu_controllers
    add column if not exists device_id bigint references devices(id) on delete set null,
    add column if not exists last_presence_at timestamp,
    add column if not exists offline_at timestamp,
    add column if not exists offline_reason varchar(64),
    add column if not exists last_status_timestamp bigint,
    add column if not exists archived boolean not null default false;

update dtu_controllers
set archived = true
where last_register_at is null;

alter table dtu_controllers drop constraint if exists chk_dtu_controllers_record_source;
update dtu_controllers set record_source = 'MQTT' where last_register_at is not null;
update dtu_controllers set record_source = 'ARCHIVED' where last_register_at is null;
alter table dtu_controllers add constraint chk_dtu_controllers_record_source
    check (record_source in ('MQTT', 'ARCHIVED'));
create index if not exists idx_dtu_controllers_presence
    on dtu_controllers(online_status, last_presence_at)
    where archived = false;

alter table dtu_panels
    add column if not exists device_id bigint references devices(id) on delete set null,
    add column if not exists active boolean not null default true,
    add column if not exists last_seen_at timestamp;
update dtu_panels set last_seen_at = coalesce(last_poll_time, updated_at, created_at);
create index if not exists idx_dtu_panels_device_id on dtu_panels(device_id);

-- 已经通过 REGISTER 入库的设备立即进入统一资产，不必等待下一次注册。
insert into devices(device_id, device_type, source_type, customer_id, profile_status, status, created_at, updated_at)
select dtu.code, 'DTU', 'MQTT', dtu.customer_id, 'PENDING_MODEL', 'ACTIVE',
       coalesce(dtu.created_at, now()), now()
from dtu_controllers dtu
where dtu.last_register_at is not null
on conflict (customer_id, device_type, device_id) where source_type = 'MQTT' do nothing;

update dtu_controllers dtu
set device_id = device.id
from devices device
where device.source_type = 'MQTT'
  and device.device_type = 'DTU'
  and device.customer_id = dtu.customer_id
  and device.device_id = dtu.code
  and dtu.last_register_at is not null;

insert into devices(device_id, device_type, source_type, customer_id, profile_status, status, created_at, updated_at)
select panel.panel_id, 'ELECTRONIC_PATCH_PANEL', 'MQTT', dtu.customer_id, 'PENDING_MODEL', 'ACTIVE',
       coalesce(panel.created_at, now()), now()
from dtu_panels panel
join dtu_controllers dtu on dtu.id = panel.dtu_id
where dtu.last_register_at is not null
on conflict (customer_id, device_type, device_id) where source_type = 'MQTT' do nothing;

update dtu_panels panel
set device_id = device.id
from dtu_controllers dtu, devices device
where dtu.id = panel.dtu_id
  and device.source_type = 'MQTT'
  and device.device_type = 'ELECTRONIC_PATCH_PANEL'
  and device.customer_id = dtu.customer_id
  and device.device_id = panel.panel_id;

update nms_patch_panels nms
set device_id = panel.device_id
from dtu_panels panel
where panel.dtu_id = nms.dtu_id
  and panel.panel_id = nms.panel_code
  and panel.device_id is not null;
