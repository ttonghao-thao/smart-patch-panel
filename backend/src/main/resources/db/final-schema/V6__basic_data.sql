create table device_types (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null check (btrim(name) <> ''),
    builtin boolean not null default false,
    enabled boolean not null default true,
    sort_order integer not null default 0,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    supports_rack boolean not null default true,
    supports_ports boolean not null default true,
    supports_ip boolean not null default true
);

create table port_types (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null check (btrim(name) <> ''),
    builtin boolean not null default false,
    enabled boolean not null default true,
    sort_order integer not null default 0,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    interface_category varchar(16) not null default 'LEGACY'
        check (interface_category in ('COPPER', 'SLOT', 'FIBER', 'CONTROL', 'POWER', 'LEGACY')),
    media varchar(64) not null default 'UNKNOWN'
        check (media ~ '^(COPPER|FIBER|POWER|OTHER|UNKNOWN)(,(COPPER|FIBER|POWER|OTHER|UNKNOWN))*$')
);

create table info_point_types (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null check (btrim(name) <> ''),
    builtin boolean not null default false,
    enabled boolean not null default true,
    sort_order integer not null default 0,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    color varchar(7) check (color ~ '^#[0-9a-fA-F]{6}$')
);

create table room_types (
    id bigserial primary key,
    code varchar(64) not null unique,
    name varchar(128) not null check (btrim(name) <> ''),
    builtin boolean not null default false,
    enabled boolean not null default true,
    sort_order integer not null default 0,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    base_category varchar(8) not null default 'NORMAL'
        check (base_category in ('NORMAL', 'WIRING'))
);

insert into device_types(code, name, builtin, sort_order, supports_ports, supports_ip) values
    ('DTU', 'DTU', true, 10, true, true),
    ('ELECTRONIC_PATCH_PANEL', '配线架', true, 20, true, true),
    ('SWITCH', '交换机', true, 30, true, true),
    ('CABLE_MANAGER', '理线架', true, 40, false, false);

insert into port_types(code, name, builtin, sort_order, interface_category, media) values
    ('RJ45', 'RJ45', true, 10, 'COPPER', 'COPPER'),
    ('RJ11', 'RJ11', true, 20, 'COPPER', 'COPPER'),
    ('SFP', 'SFP', true, 30, 'SLOT', 'COPPER,FIBER'),
    ('SFP+', 'SFP+', true, 40, 'SLOT', 'COPPER,FIBER'),
    ('SFP28', 'SFP28', true, 50, 'SLOT', 'COPPER,FIBER'),
    ('QSFP+', 'QSFP+', true, 60, 'SLOT', 'COPPER,FIBER'),
    ('QSFP28', 'QSFP28', true, 70, 'SLOT', 'COPPER,FIBER'),
    ('QSFP56', 'QSFP56', true, 80, 'SLOT', 'COPPER,FIBER'),
    ('QSFP-DD', 'QSFP-DD', true, 90, 'SLOT', 'COPPER,FIBER'),
    ('LC', 'LC', true, 100, 'FIBER', 'FIBER'),
    ('SC', 'SC', true, 110, 'FIBER', 'FIBER'),
    ('FC', 'FC', true, 120, 'FIBER', 'FIBER'),
    ('ST', 'ST', true, 130, 'FIBER', 'FIBER'),
    ('MPO', 'MPO', true, 140, 'FIBER', 'FIBER'),
    ('MTP', 'MTP', true, 150, 'FIBER', 'FIBER'),
    ('USB-A', 'USB-A', true, 160, 'CONTROL', 'OTHER'),
    ('USB-C', 'USB-C', true, 170, 'CONTROL', 'OTHER'),
    ('MINI-USB', 'Mini-USB', true, 180, 'CONTROL', 'OTHER'),
    ('DB9', 'DB9', true, 190, 'CONTROL', 'OTHER'),
    ('TERMINAL', '接线端子', true, 200, 'CONTROL', 'OTHER'),
    ('IEC-C13', 'IEC C13', true, 210, 'POWER', 'POWER'),
    ('IEC-C14', 'IEC C14', true, 220, 'POWER', 'POWER'),
    ('IEC-C19', 'IEC C19', true, 230, 'POWER', 'POWER'),
    ('IEC-C20', 'IEC C20', true, 240, 'POWER', 'POWER'),
    ('DC-TERMINAL', 'DC 接线端子', true, 250, 'POWER', 'POWER'),
    ('DC-BARREL', 'DC 圆形接口', true, 260, 'POWER', 'POWER'),
    ('USB', 'USB（历史）', true, 270, 'LEGACY', 'UNKNOWN'),
    ('CONSOLE', 'CONSOLE（历史）', true, 280, 'LEGACY', 'UNKNOWN');
update port_types set enabled = false where interface_category = 'LEGACY';

insert into info_point_types(code, name, builtin, sort_order) values
    ('DATA', '数据', true, 10), ('VOICE', '语音', true, 20),
    ('ACCESS_CONTROL', '门禁', true, 30), ('SURVEILLANCE', '监控', true, 40),
    ('AP', 'AP', true, 50), ('PRINTER', '打印机', true, 60), ('OTHER', '其他', true, 70);

insert into room_types(code, name, builtin, sort_order, base_category) values
    ('NORMAL', '普通房间', true, 10, 'NORMAL'),
    ('OFFICE', '办公室', true, 20, 'NORMAL'),
    ('MEETING_ROOM', '会议室', true, 30, 'NORMAL'),
    ('CLASSROOM', '教室', true, 40, 'NORMAL'),
    ('LABORATORY', '实验室', true, 50, 'NORMAL'),
    ('LOBBY', '大厅', true, 60, 'NORMAL'),
    ('CORRIDOR', '走廊', true, 70, 'NORMAL'),
    ('STORAGE', '仓库', true, 80, 'NORMAL'),
    ('WIRING', '配线间', true, 90, 'WIRING'),
    ('ELV_ROOM', '弱电间', true, 100, 'WIRING'),
    ('NETWORK_ROOM', '网络机房', true, 110, 'WIRING'),
    ('DATA_CENTER', '数据中心机房', true, 120, 'WIRING'),
    ('TELECOM_ROOM', '通信设备间', true, 130, 'WIRING');

-- Keep original codes, including unexpected case, spelling and blank legacy values.
insert into device_types(code, name, enabled, remark)
select distinct device_type, '历史类型 · ' || device_type, false, '迁移保留原值，启用前需核对'
from devices where device_type is not null on conflict (code) do nothing;
insert into port_types(code, name, enabled, remark)
select code, '历史接口 · ' || code, false, '物理接口及用途待核对'
from (select port_type as code from ports union select port_type from device_model_ports) history
where code is not null on conflict (code) do nothing;
insert into info_point_types(code, name, enabled, remark)
select distinct point_type, '历史类型 · ' || point_type, false, '迁移保留原值，启用前需核对'
from info_points where point_type is not null on conflict (code) do nothing;

alter table device_models drop constraint ck_device_models_device_category;
alter table device_models add foreign key (device_category) references device_types(code);
alter table devices add foreign key (device_type) references device_types(code);
alter table device_model_ports add foreign key (port_type) references port_types(code);
alter table ports add foreign key (port_type) references port_types(code);
alter table info_points add foreign key (point_type) references info_point_types(code);
alter table info_points alter column point_type set default 'DATA';

alter table rooms add column classification_code varchar(64) references room_types(code);
update rooms set classification_code = case when wiring_room then 'WIRING' else 'NORMAL' end,
                 room_type = case when wiring_room then 'WIRING' else 'NORMAL' end;
alter table rooms alter column classification_code set not null;

alter table device_model_ports add column port_purpose varchar(16) not null default 'UNKNOWN'
    check (port_purpose in ('BUSINESS', 'MANAGEMENT', 'CONSOLE', 'CONTROL', 'POWER', 'OTHER', 'UNKNOWN'));
alter table ports add column port_purpose varchar(16) not null default 'UNKNOWN'
    check (port_purpose in ('BUSINESS', 'MANAGEMENT', 'CONSOLE', 'CONTROL', 'POWER', 'OTHER', 'UNKNOWN'));

-- The built-in model and explicit interface/name evidence are sufficient for these known roles.
update device_model_ports p set port_purpose = case
    when upper(p.port_name) = 'CONSOLE' then 'CONSOLE'
    when m.device_category = 'DTU' then 'MANAGEMENT'
    else 'BUSINESS' end
from device_models m
where m.id = p.model_id and m.system_default and p.visual_role = 'PORT' and p.port_type = 'RJ45';
update ports p set port_purpose = m.port_purpose
from device_model_ports m where m.id = p.model_port_id and p.port_type = m.port_type;

create index idx_device_models_basic_type on device_models(device_category);
create index idx_devices_basic_type on devices(device_type);
create index idx_model_ports_basic_type on device_model_ports(port_type);
create index idx_ports_basic_type on ports(port_type);
create index idx_points_basic_type on info_points(point_type);
create index idx_rooms_classification on rooms(classification_code);

-- FOR SHARE serializes a new assignment against catalog edits and deletion.
create function spp_require_enabled_type(catalog regclass, code_value text)
returns void language plpgsql as $$
declare
    usable boolean;
begin
    execute format('select enabled from %s where code = $1 for share', catalog)
        into usable using code_value;
    if usable is distinct from true then
        raise exception using errcode = '23514', constraint = 'spp_catalog_assignment',
            message = '分类不存在或已停用：' || coalesce(code_value, '（空值）');
    end if;
end;
$$;

create function spp_validate_basic_assignment()
returns trigger language plpgsql as $$
declare
    new_code text := to_jsonb(new)->>tg_argv[1];
begin
    if tg_op = 'UPDATE' and new_code is not distinct from (to_jsonb(old)->>tg_argv[1]) then
        return new;
    end if;
    -- Nullable legacy/physical observation paths remain compatible.
    if new_code is not null then
        perform spp_require_enabled_type(tg_argv[0]::regclass, new_code);
    end if;
    return new;
end;
$$;

create trigger spp_model_type before insert or update of device_category on device_models
    for each row execute function spp_validate_basic_assignment('device_types', 'device_category');
create trigger spp_asset_type before insert or update of device_type on devices
    for each row execute function spp_validate_basic_assignment('device_types', 'device_type');
create trigger spp_model_port_type before insert or update of port_type on device_model_ports
    for each row execute function spp_validate_basic_assignment('port_types', 'port_type');
create trigger spp_point_type before insert or update of point_type on info_points
    for each row execute function spp_validate_basic_assignment('info_point_types', 'point_type');

create function spp_derive_room_classification()
returns trigger language plpgsql as $$
declare
    base text;
begin
    if new.classification_code is null or (
        tg_op = 'UPDATE' and new.classification_code is not distinct from old.classification_code
        and new.classification_code in ('NORMAL', 'WIRING')
        and new.wiring_room is distinct from old.wiring_room
    ) then
        new.classification_code := case when new.wiring_room then 'WIRING' else 'NORMAL' end;
    end if;
    if tg_op = 'INSERT' or new.classification_code is distinct from old.classification_code then
        perform spp_require_enabled_type('room_types', new.classification_code);
    end if;
    select base_category into strict base from room_types where code = new.classification_code;
    if tg_op = 'UPDATE' and base = 'NORMAL' and old.wiring_room
        and exists (select 1 from racks where room_id = old.id) then
        raise exception using errcode = '23514', constraint = 'spp_catalog_assignment',
            message = '该房间已包含机柜，不能改为普通房间';
    end if;
    new.room_type := base;
    new.normal_room := base = 'NORMAL';
    new.wiring_room := base = 'WIRING';
    return new;
end;
$$;
create trigger spp_room_classification before insert or update of classification_code, room_type, normal_room, wiring_room on rooms
    for each row execute function spp_derive_room_classification();

create or replace function validate_rack_wiring_room()
returns trigger language plpgsql as $$
begin
    perform 1 from rooms where id = new.room_id and wiring_room for share;
    if not found then
        raise exception '机柜只能归属于配线间';
    end if;
    return new;
end;
$$;

-- Service type is the editable information-point classification. Preserve older raw point_type values.
alter table info_points alter column service_type type varchar(64);
insert into info_point_types(code, name, enabled, remark)
select distinct service_type, '历史类型 · ' || service_type, false, '迁移保留原值，启用前需核对'
from info_points where btrim(service_type) <> '' on conflict (code) do nothing;
create function spp_info_point_service_type()
returns trigger language plpgsql as $$
begin
    if tg_op = 'UPDATE' and new.service_type is not distinct from old.service_type then
        return new;
    end if;
    new.service_type := coalesce(nullif(new.service_type, ''), 'DATA');
    perform spp_require_enabled_type('info_point_types', new.service_type);
    return new;
end;
$$;
create trigger spp_point_service_type before insert or update of service_type on info_points
    for each row execute function spp_info_point_service_type();
alter table info_points add column service_type_reference varchar(64)
    generated always as (case when btrim(service_type) = '' then null else service_type end) stored references info_point_types(code);
create index idx_points_basic_service_type on info_points(service_type_reference);

alter table cad_info_point_candidates drop constraint ck_cad_info_point_candidate_service;
alter table cad_info_point_candidates alter column service_type type varchar(64);
alter table cad_info_point_candidates add foreign key (service_type) references info_point_types(code);
create trigger spp_cad_point_service_type before insert or update of service_type on cad_info_point_candidates
    for each row execute function spp_validate_basic_assignment('info_point_types', 'service_type');

alter table cad_room_candidates add column proposed_classification varchar(64) references room_types(code);
create trigger spp_cad_room_type before insert or update of proposed_classification on cad_room_candidates
    for each row execute function spp_validate_basic_assignment('room_types', 'proposed_classification');
