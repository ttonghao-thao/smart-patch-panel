-- Classify the endpoint role without rewriting device or model identities.
create function is_passive_panel_type(kind text) returns boolean language sql immutable strict as $$
    select kind <> 'ELECTRONIC_PATCH_PANEL' and upper(kind) ~ 'PATCH|PANEL|配线'
        and upper(kind) !~ 'SWITCH|交换机|DTU'
$$;

create or replace function is_passive_panel(endpoint bigint) returns boolean language sql stable strict as $$
    select is_passive_panel_type(d.device_type) from ports p join devices d on d.id=p.device_id where p.id=endpoint
$$;

create or replace view rack_link_locations as
select l.id,l.rack_id switch_rack_id,sd.id switch_device_id,sd.device_id switch_code,
    sr.path switch_path,sp.port_name switch_port,pd.rack_id panel_rack_id,pd.id panel_device_id,
    pd.device_id panel_code,pr.path panel_path,pp.port_name panel_port,
    coalesce(pd.rack_id<>sd.rack_id,false) cross_rack,l.info_point_id,i.code point_code,
    l.port_a_id,l.port_b_id,sr.domain_label switch_domain,o.dtu_id controlling_dtu_id,
    case when pp.id is null then sr.default_dtu_id else o.dtu_id end management_domain_id,
    case when pp.id is null then sr.domain_label when is_passive_panel_type(pd.device_type) then '普通配线架（无 DTU）' else coalesce(c.code,'归属未确认') end link_domain,pd.device_type as panel_type
from planned_port_links l join ports sp on sp.id=l.port_a_id join devices sd on sd.id=sp.device_id
join rack_domains sr on sr.rack_id=sd.rack_id
left join ports pp on pp.id=l.port_b_id left join devices pd on pd.id=pp.device_id
left join rack_location pr on pr.rack_id=pd.rack_id left join panel_asset_ownership o on o.device_id=pd.id
left join dtu_controllers c on c.id=o.dtu_id left join info_points i on i.id=l.info_point_id
where l.status='ACTIVE';
