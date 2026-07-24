update rooms
set normal_room = false,
    wiring_room = true,
    room_type = 'WIRING',
    updated_at = now()
where normal_room = true and wiring_room = true;

update rooms
set normal_room = true,
    wiring_room = false,
    room_type = 'NORMAL',
    updated_at = now()
where coalesce(normal_room, false) = false and coalesce(wiring_room, false) = false;

alter table rooms
    drop constraint if exists ck_rooms_exactly_one_type;

alter table rooms
    add constraint ck_rooms_exactly_one_type
    check (normal_room <> wiring_room);

create unique index if not exists uk_rooms_floor_code_ci
    on rooms(floor_id, lower(code))
    where floor_id is not null and code is not null and btrim(code) <> '';
