alter table planned_port_links alter column port_b_id drop not null,
    add constraint ck_direct_point check (port_b_id is not null or
        status<>'ACTIVE' or info_point_id is not null);
create unique index uk_active_switch_endpoint on planned_port_links(port_a_id) where status='ACTIVE';
alter table link_event_correlations alter column patch_port_id drop not null;
alter table nms_switch_cli_configs add column protocol text not null default 'SSH',
    alter column host_key_fingerprint drop not null,
    add constraint ck_cli_protocol check ((protocol='SSH' and host_key_fingerprint is not null)
        or (protocol='TELNET' and host_key_fingerprint is null));
alter table nms_vct_jobs add column target_cli_port integer;
update nms_vct_jobs j set target_cli_port=c.ssh_port from nms_switch_cli_configs c
where j.switch_id=c.switch_id and j.status='PENDING';

create or replace view link_endpoints as
select l.id as planned_link_id,l.updated_at as plan_version,l.rack_id,l.info_point_id,
    l.port_a_id,l.port_b_id,pp.port_id as panel_port,pr.dtu_id,pr.panel_id,pr.communication,
    pr.management_port,mp.id as panel_source_id,sp.id as switch_port_id,sp.switch_id,sp.if_index,
    concat_ws(' / ',b.name,f.name,room.name,r.name,sd.device_id,a.port_name,pd.device_id,pp.port_name,ip.code) as location,
    regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') as expected_mac
from planned_port_links l join ports a on a.id=l.port_a_id join devices sd on sd.id=a.device_id
left join ports pp on pp.id=l.port_b_id left join devices pd on pd.id=pp.device_id
join racks r on r.id=l.rack_id left join info_points ip on ip.id=l.info_point_id
left join rooms room on room.id=coalesce(ip.room_id,r.room_id)
left join floors f on f.id=room.floor_id left join buildings b on b.id=f.building_id
left join info_point_profiles profile on profile.info_point_id=ip.id
left join lateral (select p.* from panel_runtime p where p.device_id=pd.id and p.active
    and not exists(select from dtu_panels other where other.active and other.device_id=pd.id and other.id<>p.id)) pr on true
left join nms_patch_panel_ports mp on mp.dtu_id=pr.dtu_id and mp.panel_id=pr.panel_id and mp.port_no=pp.port_id
left join nms_switches sw on sw.device_id=sd.id and sd.status='ACTIVE'
left join nms_switch_ports sp on sp.switch_id=sw.id and sp.device_port_id=a.id and sp.status<>'STALE'
where l.status='ACTIVE';
