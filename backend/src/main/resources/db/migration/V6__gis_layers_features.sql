create table gis_layers (
    id bigserial primary key,
    campus_id bigint references campuses(id) on delete cascade,
    floor_id bigint references floors(id) on delete cascade,
    layer_code varchar(128) not null,
    layer_name varchar(128) not null,
    layer_type varchar(64) not null default 'CUSTOM',
    geometry_type varchar(64) not null default 'MIXED',
    source_type varchar(64) not null default 'MANUAL',
    visible boolean not null default true,
    editable boolean not null default true,
    z_index integer not null default 100,
    style_json text,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_gis_layers_campus_id on gis_layers(campus_id);
create index idx_gis_layers_floor_id on gis_layers(floor_id);
create unique index uk_gis_layers_campus_code on gis_layers(campus_id, layer_code) where campus_id is not null;
create unique index uk_gis_layers_floor_code on gis_layers(floor_id, layer_code) where floor_id is not null;

create table gis_features (
    id bigserial primary key,
    layer_id bigint not null references gis_layers(id) on delete cascade,
    feature_code varchar(128),
    feature_name varchar(128),
    feature_type varchar(64),
    geometry_json text not null,
    properties_json text,
    source_entity_id bigint,
    source_entity_type varchar(64),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index idx_gis_features_layer_id on gis_features(layer_id);
create index idx_gis_features_source on gis_features(source_entity_type, source_entity_id);
