create index if not exists idx_dynamic_links_endpoint
    on dynamic_links(source_type, source_id, target_type, target_id);

create index if not exists idx_dynamic_links_status
    on dynamic_links(status);

create index if not exists idx_dynamic_link_events_endpoint_time
    on dynamic_link_events(source_type, source_id, target_type, target_id, event_time desc);

create index if not exists idx_alerts_status_severity
    on alerts(status, severity);

create index if not exists idx_alerts_type_last_seen
    on alerts(alert_type, last_seen_at desc);

create index if not exists idx_commands_status_type
    on commands(status, command_type);

create index if not exists idx_dtu_controllers_online_status
    on dtu_controllers(online_status, alarm_status);

create index if not exists idx_work_orders_status_priority
    on work_orders(status, priority);

create index if not exists idx_inspection_records_target
    on inspection_records(target_type, target_id);

create index if not exists idx_webhook_deliveries_status
    on webhook_deliveries(status, event_type);
