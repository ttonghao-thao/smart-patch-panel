with duplicate_buildings as (
    select id,
           row_number() over (partition by name order by id) as duplicate_no
    from buildings
)
update buildings b
set name = left(b.name, 96) || '-dup-' || b.id,
    updated_at = now()
from duplicate_buildings d
where b.id = d.id
  and d.duplicate_no > 1;

with duplicate_floors as (
    select id,
           row_number() over (partition by building_id, floor_no order by id) as duplicate_no
    from floors
    where building_id is not null
)
update floors f
set floor_no = case
        when f.floor_no < 0 then (-1000000 - f.id)::integer
        else (1000000 + f.id)::integer
    end,
    name = left(f.name, 96) || '-dup-' || f.id,
    updated_at = now()
from duplicate_floors d
where f.id = d.id
  and d.duplicate_no > 1;

create unique index if not exists uk_buildings_name on buildings(name);
create unique index if not exists uk_floors_building_floor_no on floors(building_id, floor_no);
