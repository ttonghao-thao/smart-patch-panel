-- Geometry belongs to a drawing. Draft and published revisions can coexist.
create table campus_plans (
    id bigserial primary key,
    name varchar(128) not null unique,
    version bigint not null default 1,
    published_version bigint,
    updated_at timestamptz not null default now()
);
create table campus_drawings (
    id bigserial primary key,
    plan_id bigint not null references campus_plans(id),
    filename text not null,
    source_key text not null,
    geometry jsonb not null,
    unique(plan_id,id)
);
create table campus_revisions (
    plan_id bigint not null references campus_plans(id),
    version bigint not null,
    drawing_id bigint not null,
    state jsonb not null,
    routes jsonb not null,
    operator varchar(255) not null,
    created_at timestamptz not null default now(),
    published boolean not null default false,
    primary key(plan_id,version),
    foreign key(plan_id,drawing_id) references campus_drawings(plan_id,id)
);
create table campus_building_refs (
    plan_id bigint not null references campus_plans(id),
    building_id bigint not null references buildings(id) on delete restrict,
    primary key(plan_id,building_id)
);
create index campus_refs_by_building on campus_building_refs(building_id);
