-- P0 MQTT data-correctness baseline. Keep physical observation, compliance and
-- alarm lifecycles independently ordered so equal-time messages cannot overwrite
-- each other merely because they arrive in a different order.
alter table dtu_port_states
    add column if not exists physical_payload_timestamp bigint,
    add column if not exists compliance_payload_timestamp bigint,
    add column if not exists alarm_payload_timestamp bigint;

alter table nms_patch_panel_ports
    add column if not exists physical_payload_timestamp bigint,
    add column if not exists compliance_payload_timestamp bigint,
    add column if not exists alarm_payload_timestamp bigint,
    add column if not exists mapping_version bigint not null default 0,
    add column if not exists pending_expected_jumper_uid varchar(128),
    add column if not exists pending_mapping_version bigint,
    add column if not exists applied_expected_jumper_uid varchar(128),
    add column if not exists applied_mapping_version bigint,
    add column if not exists mapping_sync_status varchar(32) not null default 'PENDING',
    add column if not exists mapping_last_published_at timestamp,
    add column if not exists mapping_applied_at timestamp,
    add column if not exists mapping_last_error_code integer,
    add column if not exists mapping_last_error_message varchar(1000);

create table if not exists nms_mapping_sync_targets (
    id bigserial primary key,
    command_id bigint not null references commands(id) on delete cascade,
    patch_panel_port_id bigint not null references nms_patch_panel_ports(id) on delete cascade,
    expected_jumper_uid varchar(128),
    mapping_version bigint not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(command_id, patch_panel_port_id)
);

create index if not exists idx_nms_mapping_sync_targets_command on nms_mapping_sync_targets(command_id);
create index if not exists idx_nms_panel_ports_mapping_state on nms_patch_panel_ports(mapping_sync_status, pending_mapping_version);

-- Existing planned mapping is the desired value. Any change must become pending
-- until the DTU positively confirms the matching CONTROL command.
create or replace function sync_nms_relation_expected_mapping()
returns trigger
language plpgsql
as $$
begin
    if new.patch_panel_port_id is not null
       and (tg_op = 'INSERT' or new.expected_jumper_uid is distinct from old.expected_jumper_uid
            or new.patch_panel_port_id is distinct from old.patch_panel_port_id) then
        update nms_patch_panel_ports
        set expected_jumper_uid = new.expected_jumper_uid,
            pending_expected_jumper_uid = new.expected_jumper_uid,
            mapping_version = mapping_version + 1,
            pending_mapping_version = mapping_version + 1,
            mapping_sync_status = 'PENDING',
            mapping_last_published_at = null,
            mapping_last_error_code = null,
            mapping_last_error_message = null,
            updated_at = now()
        where id = new.patch_panel_port_id;
    end if;
    return new;
end;
$$;

drop trigger if exists trg_sync_nms_relation_expected_mapping on nms_port_relations;
create trigger trg_sync_nms_relation_expected_mapping
after insert or update of expected_jumper_uid, patch_panel_port_id on nms_port_relations
for each row execute function sync_nms_relation_expected_mapping();
