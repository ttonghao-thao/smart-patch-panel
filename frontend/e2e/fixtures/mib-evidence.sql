insert into buildings(id,code,name) values(1,'QA','Lab');
insert into floors(id,building_id,floor_no,name) values(1,1,1,'1F');
insert into rooms(id,floor_id,code,name,wiring_room,normal_room) values(1,1,'M1','Room 1',true,true);
insert into racks(id,room_id,code,name) values(1,1,'QA','Lab');
insert into devices(id,device_id,device_type,rack_id,start_u,u_height,ip_address) values(1,'QA-SW','SWITCH',1,1,1,'192.0.2.1');
insert into ports(id,device_id,port_id,port_name,port_type) values(1,1,3,'GE0/0/3','RJ45');
insert into info_points(id,code,name,room_id,floor_id) values(1,'P81','P81',1,1);
insert into planned_port_links(id,rack_id,port_a_id,info_point_id,updated_at) values(1,1,1,1,now()-interval '1 minute');
insert into nms_switches(id,device_id,switch_code,switch_name,mgmt_ip,rack_id,online_status,collection_status,last_poll_time,last_successful_poll_at)
values(1,1,'QA-SW','QA','192.0.2.1',1,'ONLINE','COMPLETE',now(),now());
insert into nms_switch_ports(id,switch_id,device_port_id,if_index,if_name,admin_status,oper_status,last_poll_time,mac_count)
values(1,1,1,3,'GE0/0/3','UP','UP',now(),1);
insert into nms_mac_snapshots(switch_id,switch_port_id,device_port_id,mac_address,network_scope,vlan_id,fdb_status,mib_context)
values(1,1,1,'00:11:22:33:44:55','lab/blue',10,3,'Q');
insert into switch_metrics(switch_id,metrics) values(1,'{"coverage":{"FDB":{"status":"SUCCESS_DATA","columns":["17"],"coverageComplete":true}}}');
insert into mib_neighbors(switch_id,network_scope,vlan_id,if_index,ip,mac,kind,state,origin)
values(1,'lab/blue',10,18,'192.0.2.55','00:11:22:33:44:55',3,1,'IP-MIB');

insert into scan_jobs(id,scan_type,target_range,status,total_count,success_count)
values(1,'SNMP_MAC','QA-SW','SUCCESS',1,1);
update nms_mac_snapshots set scan_job_id=1 where switch_id=1;
insert into scan_results(job_id,switch_id,switch_port_id,device_port_id,if_index,ip_address,mac_address,device_name,port_name,vlan,snapshot_time,source)
select 1,1,1,1,3,'192.0.2.1',mac_address,'QA-SW','GE0/0/3','10',snapshot_time,'SNMP'
from nms_mac_snapshots where switch_id=1;
