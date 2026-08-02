-- 系统不再提供默认机柜；清理 V1/V4 写入的 RACK-001 示例机柜及其示例资源。
do $$
declare
    default_rack_id bigint;
begin
    select id
    into default_rack_id
    from racks
    where code = 'RACK-001'
      and name = '核心机柜'
    order by id
    limit 1;

    if default_rack_id is null then
        return;
    end if;

    delete from inspection_tasks
    where task_no = 'INS-001'
      and target_type = 'RACK'
      and target_id = default_rack_id;

    delete from links
    where (source_type = 'PORT' and source_id in (
        select port.id
        from ports port
        join devices device on device.id = port.device_id
        where device.rack_id = default_rack_id
    ))
       or (target_type = 'PORT' and target_id in (
        select port.id
        from ports port
        join devices device on device.id = port.device_id
        where device.rack_id = default_rack_id
    ));

    delete from ports
    where device_id in (select id from devices where rack_id = default_rack_id);

    delete from devices where rack_id = default_rack_id;
    delete from racks where id = default_rack_id;
end
$$;
