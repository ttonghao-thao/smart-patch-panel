-- Older REGISTER handlers deactivated missing panels. Explicit transfers since V12
-- stamp topology_updated_at. Never resurrect a transferred or ambiguous owner.
create view panel_asset_ownership as
with candidates as (
    select p.*, dense_rank() over (
        partition by p.device_id order by p.active desc, (p.address is not null) desc
    ) as priority
    from panel_runtime p
    join dtu_controllers c on c.id=p.dtu_id and not c.archived
    join devices a on a.id=p.device_id and a.device_type='ELECTRONIC_PATCH_PANEL'
        and a.customer_id is not distinct from c.customer_id
    where (p.active and not exists (
        select 1 from dtu_panels other where other.device_id=p.device_id and other.active
            and (other.dtu_id<>p.dtu_id or other.panel_id<>p.panel_id)
    )) or (not p.active and not p.online and p.topology_updated_at is null
        and not exists (select 1 from dtu_panels other where other.device_id=p.device_id
            and (other.active or other.dtu_id<>p.dtu_id or other.panel_id<>p.panel_id)))
), preferred as (
    select *, count(*) over (partition by device_id) as matches from candidates where priority=1
)
select id, device_id, dtu_id, panel_id, address, confirmed_position, active, last_seen_at,
       case when active then communication else 'OFFLINE' end as communication
from preferred where matches=1;

-- Some legacy records have empty or non-numeric JSON identifiers.
create function mac_context_id(raw_id text) returns bigint language sql immutable strict as $$
    select case when raw_id ~ '^[0-9]{1,18}$' then raw_id::bigint end
$$;

-- Event foreign keys are nullable on deletion. Preserve display evidence independently.
create function snapshot_mac_location() returns trigger language plpgsql as $$
declare
    context_data jsonb;
begin
    select jsonb_strip_nulls(jsonb_build_object(
        'switch_name', sw.switch_name, 'port_name', coalesce(p.port_name, sp.if_name),
        'info_point_id', ip.id, 'info_point_code', ip.code))
    into context_data
    from nms_switch_ports sp
    join nms_switches sw on sw.id=sp.switch_id
    left join ports p on p.id=coalesce(new.device_port_id,sp.device_port_id) and p.device_id=sw.device_id
    left join lateral (
        select min(l.info_point_id) as point_id from planned_port_links l
        where l.status='ACTIVE' and p.id in (l.port_a_id,l.port_b_id)
        having count(distinct l.info_point_id)=1
    ) current_plan on true
    left join planned_port_links plan on plan.id=mac_context_id(new.detail_json->>'planned_link_id')
    left join info_points ip on ip.id=coalesce(mac_context_id(new.detail_json->>'info_point_id'),
        case when jsonb_exists(new.detail_json,'planned_link_id') then plan.info_point_id else current_plan.point_id end)
    where sp.id=new.switch_port_id;
    new.detail_json := coalesce(context_data,'{}'::jsonb) || new.detail_json;
    return new;
end $$;
create trigger save_mac_location before insert on nms_mac_events
    for each row execute function snapshot_mac_location();
