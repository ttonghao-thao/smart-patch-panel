alter table planned_port_links
    drop constraint if exists ck_planned_port_links_active_info_point;

alter table planned_port_links
    add constraint ck_planned_port_links_active_info_point
    check (status <> 'ACTIVE' or source = 'MANUAL' or info_point_id is not null);

alter table planned_port_links
    add column if not exists version bigint not null default 0;
