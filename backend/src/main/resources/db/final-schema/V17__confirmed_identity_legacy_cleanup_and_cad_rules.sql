-- Confirmed baseline decisions C09, C10, C16 and C21.

-- A business device id identifies exactly one device across all sources and customers.
drop index if exists uk_devices_manual_device_id;
drop index if exists uk_devices_mqtt_identity;
create unique index uk_devices_device_id on devices(device_id);

-- A patch-panel asset is identified by its DTU and RS485 address. A rack/U move
-- does not change this key; changing either DTU or address creates a new asset.
alter table dtu_panels add column identity_key varchar(256);
update dtu_panels
set identity_key = dtu_id::varchar || ':' || coalesce(address::varchar, panel_id)
where identity_key is null;
alter table dtu_panels alter column identity_key set not null;
alter table dtu_panels drop constraint if exists dtu_panels_dtu_id_panel_id_key;
create unique index uk_dtu_panels_identity_key on dtu_panels(identity_key);
create index idx_dtu_panels_protocol_identity on dtu_panels(dtu_id, panel_id, active);

-- The old relation engine and inferred actual-link table have no remaining
-- product authority. Current planning and verification use planned_port_links
-- and planned_link_verifications.
drop trigger if exists trg_sync_nms_relation_expected_mapping on nms_port_relations;
drop function if exists sync_nms_relation_expected_mapping();
drop view if exists nms_relation_status_view;
alter table nms_mac_events drop column if exists relation_id;
alter table nms_mac_policies drop column if exists relation_id;
drop table if exists nms_terminal_macs;
drop table if exists nms_port_relations;
drop trigger if exists trg_actual_port_endpoint_unique on actual_port_links;
drop function if exists enforce_active_actual_port_endpoint();
drop table if exists actual_port_links;
delete from nms_service_health where component = 'CORRELATION_ENGINE';

-- Building-scoped maintainable CAD symbol rules. The source pattern uses '#'
-- as the numeric suffix placeholder, for example WL# or DATA-#.
create table cad_recognition_rules (
    id bigserial primary key,
    building_id bigint not null references buildings(id) on delete cascade,
    source_pattern varchar(128) not null,
    service_type varchar(32) not null,
    enabled boolean not null default true,
    created_by varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint ck_cad_recognition_rule_pattern check (
        length(source_pattern) - length(replace(source_pattern, '#', '')) = 1
    ),
    constraint ck_cad_recognition_rule_service check (service_type in (
        'DATA', 'VOICE', 'ACCESS_CONTROL', 'SURVEILLANCE', 'AP', 'PRINTER', 'OTHER'
    )),
    unique(building_id, source_pattern)
);
create index idx_cad_recognition_rules_building on cad_recognition_rules(building_id, enabled, id);
