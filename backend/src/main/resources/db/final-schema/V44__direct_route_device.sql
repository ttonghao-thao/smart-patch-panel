alter table planned_port_links
    add column route_device_id bigint references devices(id) on delete set null,
    add constraint ck_direct_route_device check (
        route_device_id is null or (source='MANUAL' and port_b_id is null and info_point_id is not null)
    );
create index idx_planned_route_device on planned_port_links(route_device_id) where route_device_id is not null;

-- Use the full port inventory, including ports hidden by the rack drawing.
create view rack_route_devices as
select d.id,d.rack_id
from devices d join device_models m on m.id=d.model_id
where d.status='ACTIVE' and d.rack_id is not null and d.start_u>0
  and d.device_type not in ('DTU','SWITCH','ELECTRONIC_PATCH_PANEL','PASSIVE_PATCH_PANEL')
  and m.port_count=0 and not exists(select from ports p where p.device_id=d.id);
