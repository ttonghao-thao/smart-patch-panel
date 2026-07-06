create index if not exists idx_floor_plan_markers_room_target
    on floor_plan_markers(target_type, target_id);

create index if not exists idx_floor_plan_markers_room_type
    on floor_plan_markers(floor_id, marker_type, target_type, target_id);

create index if not exists idx_info_points_room_floor
    on info_points(room_id, floor_id);

create index if not exists idx_racks_room_id
    on racks(room_id);
