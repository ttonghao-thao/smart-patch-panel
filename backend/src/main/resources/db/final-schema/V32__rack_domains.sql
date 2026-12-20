create table dtu_rack_relations (
    id bigserial primary key,
    dtu_id bigint not null references dtu_controllers(id) on delete restrict,
    rack_id bigint not null references racks(id) on delete restrict,
    customer_id varchar(128) not null,
    manual_enabled boolean not null default false,
    is_default boolean not null default false,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(dtu_id,rack_id)
);
create unique index uk_default_rack_domain on dtu_rack_relations(rack_id) where is_default;

create view rack_location as
select r.id rack_id,r.name rack_name,r.code,r.status,f.building_id,
       concat_ws(' / ',b.name,f.name,m.name,r.name) path
from racks r left join rooms m on m.id=r.room_id left join floors f on f.id=m.floor_id
left join buildings b on b.id=f.building_id;

create view rack_customers as
select d.rack_id,d.customer_id from devices d where d.customer_id is not null
union select d.rack_id,c.customer_code from devices d join nms_switches s on s.device_id=d.id
join nms_customers c on c.id=s.customer_id
union select rack_id,customer_id from dtu_rack_relations where manual_enabled;

create view dtu_rack_scope as
with facts as (
    select c.id dtu_id,d.rack_id,'HOST' source from dtu_controllers c join devices d on d.id=c.device_id
    union all
    select o.dtu_id,d.rack_id,'PANEL_CONTROL' from panel_asset_ownership o join devices d on d.id=o.device_id
    union all
    select m.dtu_id,m.rack_id,'MANUAL' from dtu_rack_relations m join dtu_controllers c
      on c.id=m.dtu_id and c.customer_id=m.customer_id where m.manual_enabled
)
select f.dtu_id,f.rack_id,c.code,c.online_status,
       string_agg(distinct source,',' order by source) sources,
       count(*) filter(where source='PANEL_CONTROL') panel_count,
       coalesce(bool_or(m.is_default),false) is_default
from facts f join dtu_controllers c on c.id=f.dtu_id and not c.archived
join racks r on r.id=f.rack_id and r.status='ACTIVE'
left join dtu_rack_relations m on m.dtu_id=f.dtu_id and m.rack_id=f.rack_id and m.customer_id=c.customer_id
group by f.dtu_id,f.rack_id,c.code,c.online_status;

create view rack_domains as
with members as (
    select rack_id,count(*) domain_count,
           coalesce(max(dtu_id) filter(where is_default),case when count(*)=1 then min(dtu_id) end) candidate,
           string_agg(code,', ' order by dtu_id) domains
    from dtu_rack_scope group by rack_id
)
select r.*,coalesce(m.domain_count,0) domain_count,m.domains,
       case when x.id is null or x.dtu_id=m.candidate then m.candidate end default_dtu_id,
       case when x.id is not null and x.dtu_id is distinct from m.candidate then '默认失效'
            when m.domain_count is null then '未关联' else coalesce(c.code,'待指定') end domain_label,
       x.dtu_id explicit_default
from rack_location r left join members m using(rack_id)
left join dtu_rack_relations x on x.rack_id=r.rack_id and x.is_default
left join dtu_controllers c on c.id=m.candidate;
