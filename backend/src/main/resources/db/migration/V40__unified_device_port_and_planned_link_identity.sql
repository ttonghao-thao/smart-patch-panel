-- 设备实例只使用业务设备ID；数据库主键 id 仅供内部关联。
alter table devices drop constraint if exists ck_devices_name_not_blank;
alter table devices drop constraint if exists ck_devices_asset_no_not_blank;
alter table devices rename column asset_no to device_id;
alter table devices alter column device_id type varchar(32) using left(btrim(device_id), 32);
alter table devices alter column device_id set not null;
alter table devices add constraint ck_devices_device_id_not_blank check (btrim(device_id) <> '');
alter table devices drop column if exists device_alias;
alter table devices drop column if exists name;
create unique index if not exists uk_devices_device_id on devices(device_id);

-- 端口业务ID来自型号端口识别顺序；端口名称是 GE 0/0/5、GE5、P21 等可读标识。
alter table ports rename column name to port_name;
alter table ports add column if not exists port_id integer;

update ports port
set port_id = template.port_order
from device_model_ports template
where template.id = port.model_port_id
  and port.port_id is null;

with known_max as (
    select device_id, coalesce(max(port_id), 0) as max_port_id
    from ports
    group by device_id
),
fallback_ports as (
    select port.id,
           (known.max_port_id + row_number() over (partition by port.device_id order by port.id))::integer as fallback_port_id
    from ports port
    join known_max known on known.device_id is not distinct from port.device_id
    where port.port_id is null
)
update ports port
set port_id = fallback.fallback_port_id
from fallback_ports fallback
where fallback.id = port.id;

alter table ports alter column port_id set not null;
alter table ports alter column port_name set not null;
alter table ports add constraint ck_ports_port_id_positive check (port_id > 0);
create unique index if not exists uk_ports_device_business_port on ports(device_id, port_id);

-- 规划链路闭环到一个信息点，并记录来自手动创建还是静态导入。
alter table planned_port_links add column if not exists info_point_id bigint references info_points(id) on delete set null;
alter table planned_port_links add column if not exists source varchar(16) not null default 'MANUAL';
alter table planned_port_links add column if not exists static_link_id bigint references static_links(id) on delete set null;

-- 规划链路固定 A 端为交换机、B 端为配线架，避免前端再猜测端点方向。
update planned_port_links planned
set port_a_id = planned.port_b_id,
    port_b_id = planned.port_a_id
from ports port_a
join devices device_a on device_a.id = port_a.device_id,
     ports port_b
join devices device_b on device_b.id = port_b.device_id
where port_a.id = planned.port_a_id
  and port_b.id = planned.port_b_id
  and upper(coalesce(device_a.device_type, '')) not like '%SWITCH%'
  and coalesce(device_a.device_type, '') not like '%交换机%'
  and (
      upper(coalesce(device_b.device_type, '')) like '%SWITCH%'
      or coalesce(device_b.device_type, '') like '%交换机%'
  );

with static_candidates as (
    select static_link.id as static_link_id,
           static_link.info_point_id,
           switch_node.ref_id as switch_port_id,
           panel_node.ref_id as panel_port_id,
           row_number() over (
               partition by switch_node.ref_id, panel_node.ref_id
               order by static_link.id desc
           ) as candidate_order
    from static_links static_link
    join static_link_nodes switch_node
      on switch_node.static_link_id = static_link.id
     and switch_node.node_type = 'SWITCH_PORT'
    join static_link_nodes panel_node
      on panel_node.static_link_id = static_link.id
     and panel_node.node_type in ('PATCH_PANEL_PORT', 'IDF_PATCH_PORT', 'SWITCH_PATCH_PORT')
    where static_link.status = 'ACTIVE'
)
update planned_port_links planned
set info_point_id = candidate.info_point_id,
    source = 'STATIC',
    static_link_id = candidate.static_link_id
from static_candidates candidate
where candidate.candidate_order = 1
  and planned.status = 'ACTIVE'
  and (
      (planned.port_a_id = candidate.switch_port_id and planned.port_b_id = candidate.panel_port_id)
      or
      (planned.port_a_id = candidate.panel_port_id and planned.port_b_id = candidate.switch_port_id)
  );

-- 旧版本允许 DTU 参与规划或创建不含信息点的半链路；保留记录但停止作为活动规划使用。
update planned_port_links planned
set status = 'INACTIVE', updated_at = now()
from ports port_a
join devices device_a on device_a.id = port_a.device_id,
     ports port_b
join devices device_b on device_b.id = port_b.device_id
where planned.status = 'ACTIVE'
  and port_a.id = planned.port_a_id
  and port_b.id = planned.port_b_id
  and (
      planned.info_point_id is null
      or (
          upper(coalesce(device_a.device_type, '')) not like '%SWITCH%'
          and coalesce(device_a.device_type, '') not like '%交换机%'
      )
      or (
          upper(coalesce(device_b.device_type, '')) not like '%PATCH%'
          and upper(coalesce(device_b.device_type, '')) not like '%PANEL%'
          and coalesce(device_b.device_type, '') not like '%配线%'
      )
  );

alter table planned_port_links drop constraint if exists ck_planned_port_links_source;
alter table planned_port_links add constraint ck_planned_port_links_source check (source in ('MANUAL', 'STATIC'));
alter table planned_port_links drop constraint if exists ck_planned_port_links_active_info_point;
alter table planned_port_links add constraint ck_planned_port_links_active_info_point
    check (status <> 'ACTIVE' or info_point_id is not null);
create index if not exists idx_planned_port_links_info_point on planned_port_links(info_point_id);
create unique index if not exists uk_planned_port_links_active_info_point
    on planned_port_links(info_point_id)
    where status = 'ACTIVE' and info_point_id is not null;
