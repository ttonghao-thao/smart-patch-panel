alter table dtu_controllers
    add column if not exists rack_id bigint references racks(id) on delete set null,
    add column if not exists u_position integer;

create index if not exists idx_dtu_controllers_rack_id
    on dtu_controllers(rack_id);
