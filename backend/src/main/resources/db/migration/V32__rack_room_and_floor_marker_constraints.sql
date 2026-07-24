with duplicated as (
    select id,
           row_number() over (partition by floor_id, target_id order by id) as row_no
    from floor_plan_markers
    where target_type = 'ROOM'
      and marker_type in ('NORMAL_ROOM', 'WIRING_ROOM')
      and target_id is not null
)
delete from floor_plan_markers marker
using duplicated
where marker.id = duplicated.id
  and duplicated.row_no > 1;

create unique index if not exists uk_floor_plan_room_marker_once
    on floor_plan_markers(floor_id, target_id)
    where target_type = 'ROOM'
      and marker_type in ('NORMAL_ROOM', 'WIRING_ROOM')
      and target_id is not null;

alter table racks drop constraint if exists ck_racks_capacity_u;
alter table racks add constraint ck_racks_capacity_u check (capacity_u between 1 and 60);

create or replace function validate_rack_wiring_room()
returns trigger
language plpgsql
as $$
begin
    if new.room_id is null or not exists (
        select 1 from rooms where id = new.room_id and wiring_room = true
    ) then
        raise exception '机柜只能归属于配线间';
    end if;
    return new;
end;
$$;

drop trigger if exists trg_validate_rack_wiring_room on racks;
create trigger trg_validate_rack_wiring_room
before insert or update of room_id on racks
for each row execute function validate_rack_wiring_room();
