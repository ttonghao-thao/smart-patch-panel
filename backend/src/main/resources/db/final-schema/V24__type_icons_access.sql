alter table info_point_types add column icon_key varchar(128) check (icon_key ~ '^mdi:[a-z0-9-]+$');
alter table device_types
    add column icon_key varchar(128) check (icon_key ~ '^mdi:[a-z0-9-]+$'),
    add column supports_access boolean not null default true,
    add column supports_downstream boolean not null default true,
    add column supports_management boolean not null default true;

-- Preserve existing references. Capability flags govern new assignments only.
update device_types set supports_access=false, supports_downstream=false, supports_management=false
where builtin and code in ('ELECTRONIC_PATCH_PANEL','CABLE_MANAGER');
alter table access_devices add column forwarding_mode text
    check (forwarding_mode in ('UNKNOWN','BRIDGE','TUNNEL','NAT'));

create view access_assets as
select a.id,a.device_id,a.device_type,coalesce(b.name,a.vendor) brand,
    coalesce(m.model_code,a.model) model,a.ip_address,a.status
from devices a left join device_models m on m.id=a.model_id
left join device_brands b on b.id=m.brand_id;

-- Registration code/name are stable aliases. Linked inventory owns type, model and address.
create view access_inventory as
select d.id,d.code,d.name,d.asset_id,d.mode,d.macs,d.parent_id,d.point_id,d.manager_id,
    d.interface_name,d.version,d.archived,d.forwarding_mode,a.device_id asset_code,
    case when a.id is null then d.type_code else a.device_type end type_code,
    case when a.id is null then d.brand else a.brand end brand,
    case when a.id is null then d.model else a.model end model,
    case when a.id is null then d.ip else a.ip_address end ip
from access_devices d left join access_assets a on a.id=d.asset_id;

alter table device_types add column category_name varchar(64);

-- Snapshot the destination at registration time. Never infer historical locations from today's tree.
create function access_event_destination() returns trigger language plpgsql as $$
declare
    registration jsonb := new.current_value::jsonb;
    destination bigint := (registration->>'point_id')::bigint;
begin
    if destination is null and registration->>'parent_id' is not null then
        select point_id into destination from access_tree where id=(registration->>'parent_id')::bigint limit 1;
    end if;
    new.context := new.context || jsonb_build_object('point_id',destination);
    return new;
end $$;
create trigger access_event_destination before insert on access_events for each row
    when (new.kind in ('REGISTER','CHANGE','ARCHIVE')) execute function access_event_destination();
