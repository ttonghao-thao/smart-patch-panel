-- Disposable, freshly migrated test database only. Start once with bootstrap admin first.
begin;
do $$ begin
    if current_database() not like 'ic_test_%' or exists(select from buildings)
        or (select count(*) from app_user) <> 1 then
        raise exception 'Require an empty ic_test_* database with one bootstrap user';
    end if;
end $$;
insert into buildings(code,name,floor_count) values('IC','IC',3);
insert into floors(building_id,name,floor_no) select 1,'F'||i,i from generate_series(1,3) i;
insert into rooms(floor_id,code,name,classification_code) select i,'R'||i,'R'||i,'NORMAL' from generate_series(1,3) i;
insert into map_assets(floor_id,file_name,file_url,content_type)
    select i,'map.png','/device-panels/default-dtu-1u-front.png','image/png' from generate_series(1,3) i;
insert into info_points(floor_id,room_id,map_asset_id,x_percent,y_percent,code,name,service_type)
    select i,i,i,5+j%12*8,10+j/12*18,'IC-'||i||'-'||j,'IC-'||i||'-'||j,case when j%2=0 then 'AP' else 'DATA' end
    from generate_series(1,3)i,generate_series(0,59)j;
insert into app_user(username,password,name,role,active,password_change_required,menu_paths)
    select 'ic_' || r,password,r,r,true,false,'/screen,/workbench/dtu-monitor,/building-workbench,/cad-imports,/racks,/devices,/ports,/info-points,/nms/topology,/service/commands,/phase2/reports,/system/config,/system/basic-data,/system/device-info,/system/firmware-upgrade,/system/help' from app_user cross join unnest(array['ADMIN','VIEWER']) r where username='admin';
insert into devices(device_id,device_type,status,ip_address) values('IC-SW','SWITCH','ACTIVE','192.0.2.18');
commit;
