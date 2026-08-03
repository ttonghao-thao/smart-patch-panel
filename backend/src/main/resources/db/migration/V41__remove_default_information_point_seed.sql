-- 业务台账必须由用户按现场资源创建；清理 V1/V3 写入的默认信息点及示例链路。
do $$
declare
    default_info_point_id bigint;
begin
    select id
    into default_info_point_id
    from info_points
    where code = 'IP-001'
      and name = '信息点 001'
    order by id
    limit 1;

    if default_info_point_id is null then
        return;
    end if;

    update planned_port_links
    set status = 'INACTIVE', updated_at = now()
    where info_point_id = default_info_point_id
      and status = 'ACTIVE';

    delete from links
    where (source_type = 'INFO_POINT' and source_id = default_info_point_id)
       or (target_type = 'INFO_POINT' and target_id = default_info_point_id)
       or cable_code = 'CABLE-001';

    delete from static_links
    where link_code = 'SL-001'
      and name = '默认静态链路';

    delete from info_points
    where id = default_info_point_id;
end
$$;
