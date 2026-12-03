alter table planned_link_verifications
    add column query_command_id bigint references commands(id) on delete set null;

-- Re-evaluate active plans with the application's configured observation lifetime.
insert into planned_link_verifications (planned_link_id, rack_id, state, reason_code, verification_level, trigger_source)
select id, rack_id, 'PENDING', 'AWAITING_EVIDENCE', 'NONE', 'RFID_MIGRATION'
from planned_port_links where status = 'ACTIVE'
on conflict (planned_link_id) do update set
    state = 'PENDING', reason_code = 'AWAITING_EVIDENCE', verification_level = 'NONE',
    panel_status = null, panel_jumper_uid = null, panel_online = null, panel_observed_at = null,
    switch_admin_status = null, switch_oper_status = null, switch_speed_mbps = null,
    switch_mac_count = null, switch_observed_at = null, trigger_source = 'RFID_MIGRATION',
    verified_at = null, last_error = null, attempt_count = 0, updated_at = now();

-- Compare consecutive known states of the same configured port, across ifIndex changes.
create table switch_port_state_changes (
    device_port_id bigint primary key references ports(id) on delete cascade,
    admin_status varchar(32) not null,
    oper_status varchar(32) not null,
    previous_admin_status varchar(32),
    previous_oper_status varchar(32),
    observed_at timestamp not null,
    changed_at timestamp
);
insert into switch_port_state_changes(device_port_id, admin_status, oper_status, observed_at)
select device_port_id, admin_status, oper_status, last_poll_time from nms_switch_ports
where device_port_id is not null and last_poll_time is not null and status <> 'STALE'
  and admin_status in ('UP','DOWN') and oper_status in ('UP','DOWN');
