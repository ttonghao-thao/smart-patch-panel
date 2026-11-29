-- For the disposable Compose database in the cloud browser check.
begin;
insert into buildings (code, name) values ('CI-SCREEN-A', '演示办公楼'), ('CI-SCREEN-B', '演示研发楼');

insert into floors (building_id, name, floor_no)
select id, '办公楼三层', 3 from buildings where code = 'CI-SCREEN-A'
union all select id, '办公楼二层', 2 from buildings where code = 'CI-SCREEN-A'
union all select id, '研发楼一层', 1 from buildings where code = 'CI-SCREEN-B';

insert into rooms (floor_id, code, name, normal_room, wiring_room)
select id, 'CI-SCREEN-ROOM', '演示配线间', false, true from floors where name = '办公楼三层';

insert into racks (room_id, code, name)
select id, 'CI-SCREEN-RACK', '演示机柜' from rooms where code = 'CI-SCREEN-ROOM';

insert into devices (rack_id, device_id, device_type, source_type, customer_id)
select id, 'CI-SCREEN-PANEL', 'ELECTRONIC_PATCH_PANEL', 'MQTT', 'CI-SCREEN' from racks where code = 'CI-SCREEN-RACK'
union all select id, 'CI-SCREEN-ONLINE', 'DTU', 'MQTT', 'CI-SCREEN' from racks where code = 'CI-SCREEN-RACK'
union all select id, 'CI-SCREEN-OFFLINE', 'DTU', 'MQTT', 'CI-SCREEN' from racks where code = 'CI-SCREEN-RACK';

insert into dtu_controllers (code, name, customer_id, rack_id, device_id, online_status, heartbeat_time, last_presence_at)
select device_id, device_id, customer_id, rack_id, id,
    case when device_id = 'CI-SCREEN-ONLINE' then 'ONLINE' else 'OFFLINE' end, now(), now()
from devices where device_id in ('CI-SCREEN-ONLINE', 'CI-SCREEN-OFFLINE');

insert into dtu_controllers (code, name, customer_id, rack_id, online_status, archived, record_source)
select 'CI-SCREEN-ARCHIVED', '归档设备', 'CI-SCREEN', id, 'OFFLINE', true, 'ARCHIVED'
from racks where code = 'CI-SCREEN-RACK';

insert into nms_patch_panels (panel_code, panel_name, dtu_id, rack_id, device_id, port_count)
select 'CI-SCREEN-PANEL', '演示配线架', dc.id, d.rack_id, d.id, 24
from devices d cross join dtu_controllers dc
where d.device_id = 'CI-SCREEN-PANEL' and dc.code = 'CI-SCREEN-ONLINE';

insert into nms_patch_panel_ports (patch_panel_id, dtu_id, panel_id, port_no, actual_jumper_uid, compliance_status, alarm_active)
select id, dtu_id, panel_code, 1, 'CI-SCREEN-JUMPER', 'MISMATCH', true
from nms_patch_panels where panel_code = 'CI-SCREEN-PANEL';

insert into alerts (alert_no, alert_type, severity, source_type, source_id, title, last_seen_at)
select 'CI-SCREEN-CRITICAL', 'ILLEGAL_CONNECT', 'critical', 'PATCH_PANEL_PORT', id, '演示严重端口告警', now()
from nms_patch_panel_ports where panel_id = 'CI-SCREEN-PANEL';

insert into alerts (alert_no, alert_type, severity, source_type, source_id, title, last_seen_at)
select 'CI-SCREEN-WARN-' || n, 'SUSPECTED_MOVE', 'warning', 'PATCH_PANEL_PORT', null,
    '演示未定位告警 ' || n, now() - n * interval '1 minute'
from generate_series(1, 11) n;

insert into alerts (alert_no, alert_type, title, status, lifecycle_status)
values ('CI-SCREEN-CLOSED', 'SUSPECTED_MOVE', '演示已关闭告警', 'closed', 'CLOSED');

insert into mqtt_messages (topic, msg_id, customer_id, dtu_code, message_type, direction, payload)
values ('ci-screen/events', 'CI-SCREEN-EVENT', 'CI-SCREEN', 'CI-SCREEN-ONLINE', 'EVENT', 'UPLINK',
    '{"payload":{"event_type":"CONNECT","panel_id":"CI-SCREEN-PANEL","port_id":1}}'::jsonb);

insert into nms_mac_events (event_type, mac_address, message)
values ('MAC_MOVED', '02:00:00:00:00:01', '演示 MAC 迁移');

insert into commands (command_no, command_type, target_type, target_id, status)
select 'CI-SCREEN-CMD', 'QUERY_STATUS', 'DTU', id, 'RESPONDED' from dtu_controllers where code = 'CI-SCREEN-ONLINE';

commit;
