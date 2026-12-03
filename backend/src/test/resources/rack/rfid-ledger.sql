insert into buildings(id, code, name) values (1, 'QA', '核验测试楼');
insert into floors(id, building_id, floor_no, name) values (1, 1, 1, '一层');
insert into rooms(id, floor_id, code, name, wiring_room, normal_room) values (1, 1, 'QA', '配线间', true, false);
insert into racks(id, room_id, code, name) values (1, 1, 'QA', '核验机柜');
insert into devices(id, device_id, device_type, rack_id, start_u, u_height)
values (1, 'QA-SW', 'SWITCH', 1, 1, 1), (2, 'PANEL_qa_3', 'ELECTRONIC_PATCH_PANEL', 1, 2, 1);
insert into ports(id, device_id, port_id, port_name, port_type)
values (1, 1, 3, 'GE0/0/3', 'RJ45'), (2, 2, 3, '3', 'RJ45');
insert into dtu_controllers(id, code, name, customer_id, online_status, heartbeat_time, last_presence_at)
values (1, 'qa', 'QA DTU', 'QA', 'ONLINE', now(), now());
insert into dtu_panels(dtu_id, device_id, panel_id, address, position, online, identity_key)
values (1, 2, 'PANEL_qa_3', 3, 1, true, '1:3');
insert into dtu_port_states(dtu_id, panel_id, port_id, physical_status, raw_dtu_status, jumper_uid, physical_payload_timestamp)
values (1, 'PANEL_qa_3', 3, 'CONNECTED', 'CONNECTED', '65C3893F751F5301', floor(extract(epoch from now())*1000));
insert into nms_patch_panel_ports(dtu_id, panel_id, port_no, expected_jumper_uid, mapping_version,
    applied_mapping_version, applied_expected_jumper_uid, mapping_sync_status, mapping_last_error_message)
values (1, 'PANEL_qa_3', 3, '65C3893F751F5301', 2, 1, '65C3893F751F5302', 'FAILED', '测试：等待响应超时');
insert into planned_port_links(id, rack_id, port_a_id, port_b_id) values (1, 1, 1, 2);
insert into planned_link_verifications(planned_link_id, rack_id, state, reason_code, verification_level)
values (1, 1, 'UNKNOWN', 'SWITCH_PORT_UNBOUND', 'PANEL_ONLY');
insert into nms_switches(id, device_id, switch_code, switch_name, mgmt_ip, snmp_community, rack_id)
values (1, 1, 'QA-SW', 'QA', '192.0.2.1', 'qa', 1);
