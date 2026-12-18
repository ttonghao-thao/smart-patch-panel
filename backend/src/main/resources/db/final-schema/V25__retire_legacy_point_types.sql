-- Archive V6 raw values without changing the maintained purpose or relaxing any FK.
alter table info_points add column legacy_point_type varchar(64);

create temporary table retired_point_types as
select t.code from info_point_types t
where not t.builtin and not t.enabled
  and t.name = '历史类型 · ' || t.code
  and t.remark = '迁移保留原值，启用前需核对'
  and t.icon_key is null and t.color is null and t.sort_order = 0
  and not exists (select from info_points i where i.service_type_reference = t.code)
  and not exists (select from cad_info_point_candidates c where c.service_type = t.code);

update info_points set legacy_point_type = point_type, point_type = null
where point_type in (select code from retired_point_types);

delete from info_point_types where code in (select code from retired_point_types);
drop table retired_point_types;
