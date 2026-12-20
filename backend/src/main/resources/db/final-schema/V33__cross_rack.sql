create function port_rack(endpoint bigint) returns bigint language sql stable strict as $$
    select d.rack_id from ports p join devices d on d.id=p.device_id where p.id=endpoint
$$;

do $$
declare mismatches bigint[];
begin
    select array_agg(id order by id) into mismatches from planned_port_links
    where status='ACTIVE' and rack_id is distinct from port_rack(port_a_id);
    if mismatches is not null then
        raise exception 'Active switch rack mismatch, review planned_port_links IDs: %', mismatches;
    end if;
end $$;
alter table planned_port_links drop constraint planned_port_links_rack_id_fkey,
    add constraint planned_port_links_rack_id_fkey foreign key(rack_id) references racks(id) on delete restrict;
create unique index uk_active_panel_endpoint on planned_port_links(port_b_id)
    where status='ACTIVE' and port_b_id is not null;

create view rack_link_locations as
select l.id,l.rack_id switch_rack_id,sd.id switch_device_id,sd.device_id switch_code,
    sr.path switch_path,sp.port_name switch_port,pd.rack_id panel_rack_id,pd.id panel_device_id,
    pd.device_id panel_code,pr.path panel_path,pp.port_name panel_port,
    coalesce(pd.rack_id<>sd.rack_id,false) cross_rack,l.info_point_id,i.code point_code,
    l.port_a_id,l.port_b_id,sr.domain_label switch_domain,o.dtu_id controlling_dtu_id,
    case when pp.id is null then sr.default_dtu_id else o.dtu_id end management_domain_id,
    case when pp.id is null then sr.domain_label else coalesce(c.code,'归属未确认') end link_domain
from planned_port_links l join ports sp on sp.id=l.port_a_id join devices sd on sd.id=sp.device_id
join rack_domains sr on sr.rack_id=sd.rack_id
left join ports pp on pp.id=l.port_b_id left join devices pd on pd.id=pp.device_id
left join rack_location pr on pr.rack_id=pd.rack_id left join panel_asset_ownership o on o.device_id=pd.id
left join dtu_controllers c on c.id=o.dtu_id left join info_points i on i.id=l.info_point_id
where l.status='ACTIVE';
create or replace view link_endpoints as
select l.id as planned_link_id,l.updated_at as plan_version,l.rack_id,l.info_point_id,
    l.port_a_id,l.port_b_id,pp.port_id as panel_port,pr.dtu_id,pr.panel_id,pr.communication,
    pr.management_port,mp.id as panel_source_id,sp.id as switch_port_id,sp.switch_id,sp.if_index,
    concat_ws(' / ',local_rack.path,sd.device_id,'U'||sd.start_u,a.port_name,case when pd.rack_id<>sd.rack_id then remote.path end,pd.device_id,'U'||pd.start_u,pp.port_name,ctrl.code,b.name,f.name,room.name,ip.code) as location,
    regexp_replace(upper(trim(profile.mac_address)), '[:.-]', '', 'g') as expected_mac
from planned_port_links l join ports a on a.id=l.port_a_id join devices sd on sd.id=a.device_id
left join ports pp on pp.id=l.port_b_id left join devices pd on pd.id=pp.device_id
left join rack_location remote on remote.rack_id=pd.rack_id join rack_location local_rack on local_rack.rack_id=l.rack_id left join info_points ip on ip.id=l.info_point_id
left join rooms room on room.id=ip.room_id
left join floors f on f.id=room.floor_id left join buildings b on b.id=f.building_id
left join info_point_profiles profile on profile.info_point_id=ip.id
left join lateral (select p.* from panel_runtime p where p.device_id=pd.id and p.active
    and not exists(select from dtu_panels other where other.active and other.device_id=pd.id and other.id<>p.id)) pr on true
left join dtu_controllers ctrl on ctrl.id=pr.dtu_id
left join nms_patch_panel_ports mp on mp.dtu_id=pr.dtu_id and mp.panel_id=pr.panel_id and mp.port_no=pp.port_id
left join nms_switches sw on sw.device_id=sd.id and sd.status='ACTIVE'
left join nms_switch_ports sp on sp.switch_id=sw.id and sp.device_port_id=a.id and sp.status<>'STALE'
where l.status='ACTIVE';
