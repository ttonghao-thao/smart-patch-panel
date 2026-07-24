package com.smartpatch.panel.resource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ResourceRegistry {

    private final Map<String, CrudResource> resources = new LinkedHashMap<>();

    public ResourceRegistry() {
        registerOperations("import-jobs", "import_jobs",
            List.of("module", "file_name", "status", "total_count", "success_count", "failure_count", "operator_name", "remark"),
            List.of("module", "file_name", "status"));
        registerOperations("import-failures", "import_failures",
            List.of("job_id", "row_no", "source_payload", "error_message"),
            List.of("source_payload", "error_message"));
        registerOperations("export-jobs", "export_jobs",
            List.of("module", "status", "file_name", "file_url", "parameters", "operator_name"),
            List.of("module", "status", "file_name"));
        registerOperations("qr-batch-jobs", "qr_batch_jobs",
            List.of("module", "status", "item_count", "file_name", "operator_name"),
            List.of("module", "status", "file_name"));
        registerOperations("info-point-profiles", "info_point_profiles",
            List.of("info_point_id", "person_name", "phone", "department", "ip_address", "mac_address", "employee_no", "search_text"),
            List.of("person_name", "phone", "department", "ip_address", "mac_address", "employee_no", "search_text"));
        registerOperations("static-links", "static_links",
            List.of("link_code", "name", "info_point_id", "owner_department", "start_label", "end_label", "status", "remark"),
            List.of("link_code", "name", "owner_department", "start_label", "end_label"));
        registerOperations("static-link-nodes", "static_link_nodes",
            List.of("static_link_id", "node_order", "node_type", "ref_id", "label"),
            List.of("node_type", "label"));
        registerOperations("static-link-segments", "static_link_segments",
            List.of("static_link_id", "from_node_id", "to_node_id", "cable_code", "medium", "status"),
            List.of("cable_code", "medium", "status"));
        registerOperations("dynamic-link-events", "dynamic_link_events",
            List.of("event_type", "source_type", "source_id", "source_label", "target_type", "target_id", "target_label", "dtu_id", "rack_id", "payload", "process_status", "event_time"),
            List.of("event_type", "source_label", "target_label", "payload"));
        registerOperations("dynamic-links", "dynamic_links",
            List.of("source_type", "source_id", "source_label", "target_type", "target_id", "target_label", "status", "last_event_id", "connected_at", "disconnected_at"),
            List.of("source_label", "target_label", "status"));
        registerOperations("link-comparisons", "link_comparisons",
            List.of("static_link_id", "dynamic_link_id", "result_type", "message"),
            List.of("result_type", "message"));
        registerOperations("dtus", "dtu_controllers",
            List.of("code", "name", "ip_address", "serial_no", "firmware_version", "hardware_version", "customer_id", "location", "rack_id", "u_position", "panel_count", "network_type", "signal_strength", "uptime_ms", "online_status", "heartbeat_time", "alarm_status", "mqtt_connected", "rs485_status", "panel_online", "panel_offline", "last_register_at", "remark"),
            List.of("code", "name", "ip_address", "serial_no", "online_status", "alarm_status", "customer_id", "location"));
        registerOperations("dtu-bindings", "dtu_bindings",
            List.of("dtu_id", "rack_id", "device_id", "patch_panel_name"),
            List.of("patch_panel_name"));
        registerOperations("dtu-heartbeats", "dtu_heartbeats",
            List.of("dtu_id", "online_status", "message", "heartbeat_time"),
            List.of("online_status", "message"));
        registerOperations("commands", "commands",
            List.of("command_no", "command_type", "target_type", "target_id", "payload", "status", "result_message", "issued_by", "mqtt_msg_id", "customer_id", "dtu_code", "target_panel_id", "error_code", "error_message", "published_at", "responded_at", "started_at", "finished_at"),
            List.of("command_no", "command_type", "target_type", "status", "issued_by", "mqtt_msg_id", "dtu_code"));
        registerOperations("command-logs", "command_logs",
            List.of("command_id", "status", "message"),
            List.of("status", "message"));
        registerOperations("mqtt-messages", "mqtt_messages",
            List.of("topic", "msg_id", "customer_id", "dtu_code", "message_type", "direction", "payload", "processed_status", "error_message", "received_at"),
            List.of("topic", "msg_id", "customer_id", "dtu_code", "message_type", "direction", "processed_status"));
        registerOperations("mqtt-configs", "mqtt_client_configs",
            List.of("config_name", "broker_uri", "client_id", "username", "password", "root_topic", "customer_id", "customer_type", "qos", "keep_alive_seconds", "clean_session", "tls_enabled", "enabled", "status", "remark"),
            List.of("config_name", "broker_uri", "client_id", "username", "root_topic", "customer_id", "status", "remark"));
        registerOperations("dtu-panels", "dtu_panels",
            List.of("dtu_id", "panel_id", "address", "position", "online", "last_poll_time"),
            List.of("panel_id"));
        registerOperations("dtu-port-states", "dtu_port_states",
            List.of("dtu_id", "panel_id", "port_id", "status", "jumper_uid", "previous_jumper_uid", "last_event_id", "last_seen_at"),
            List.of("panel_id", "status", "jumper_uid", "last_event_id"));
        registerOperations("dtu-env-readings", "dtu_env_readings",
            List.of("dtu_id", "temperature", "humidity", "sensor_update_time"),
            List.of());
        registerOperations("alerts", "alerts",
            List.of("alert_no", "alert_type", "severity", "source_type", "source_id", "title", "content", "status", "lifecycle_status", "merge_key", "occurrence_count", "location_summary", "handler", "first_seen_at", "last_seen_at", "handled_at", "recovered_at", "closed_at"),
            List.of("alert_no", "alert_type", "severity", "title", "content", "status", "lifecycle_status", "location_summary"));
        registerOperations("alert-events", "alert_events",
            List.of("alert_id", "event_type", "operator_name", "message"),
            List.of("event_type", "operator_name", "message"));
        registerOperations("report-snapshots", "report_snapshots",
            List.of("report_type", "title", "payload"),
            List.of("report_type", "title", "payload"));
        registerOperations("device-brands", "device_brands",
            List.of("code", "name", "remark"),
            List.of("code", "name", "remark"));
        registerOperations("device-models", "device_models",
            List.of("brand_id", "model_code", "name", "device_category", "panel_image_url", "port_count", "u_height", "panel_layout", "system_default", "standard_width", "standard_height", "remark"),
            List.of("model_code", "name", "device_category", "panel_layout", "remark"));
        registerOperations("device-model-ports", "device_model_ports",
            List.of("model_id", "port_name", "port_type", "port_order", "row_no", "col_no", "x_percent", "y_percent", "width_percent", "height_percent", "original_width", "original_height", "x_px", "y_px", "width_px", "height_px", "x_ratio", "y_ratio", "width_ratio", "height_ratio", "indicator_x_percent", "indicator_y_percent", "indicator_size_percent", "visual_role"),
            List.of("port_name", "port_type"));
        registerOperations("snmp-profiles", "snmp_profiles",
            List.of("name", "version", "community", "target_range", "status", "remark"),
            List.of("name", "version", "target_range", "status"));
        registerOperations("scan-jobs", "scan_jobs",
            List.of("scan_type", "target_range", "status", "total_count", "success_count", "failure_count", "started_at", "finished_at"),
            List.of("scan_type", "target_range", "status"));
        registerOperations("scan-results", "scan_results",
            List.of("job_id", "ip_address", "mac_address", "hostname", "device_name", "port_name", "vlan", "source"),
            List.of("ip_address", "mac_address", "hostname", "device_name", "port_name", "vlan"));
        registerOperations("notification-configs", "notification_configs",
            List.of("config_key", "smtp_host", "smtp_port", "smtp_username", "smtp_password", "from_address", "enabled", "remark"),
            List.of("config_key", "smtp_host", "from_address", "remark"));
        registerOperations("notification-events", "notification_events",
            List.of("event_type", "target_user_id", "target_email", "title", "content", "status", "error_message"),
            List.of("event_type", "target_email", "title", "content", "status"));
        registerOperations("help-documents", "help_documents",
            List.of("doc_key", "title", "content", "sort_order"),
            List.of("doc_key", "title", "content"));

        registerVisualization("screen-configs", "screen_configs",
            List.of("config_key", "title", "layout_json", "theme"),
            List.of("config_key", "title", "theme"));
        registerVisualization("room-layouts", "room_layouts",
            List.of("room_id", "layout_name", "width", "depth", "height", "camera_json"),
            List.of("layout_name", "camera_json"));
        registerVisualization("rack-layouts", "rack_layouts",
            List.of("room_layout_id", "rack_id", "x", "y", "z", "rotation_y", "width", "depth", "height", "visual_status"),
            List.of("visual_status"));
        registerGis("campuses", "campuses",
            List.of("code", "name", "map_provider", "center_lat", "center_lng", "zoom", "remark"),
            List.of("code", "name", "map_provider", "remark"));
        registerGis("building-geo", "building_geo",
            List.of("campus_id", "building_id", "lat", "lng", "geometry_json"),
            List.of("geometry_json"));
        registerGis("ducts", "ducts",
            List.of("campus_id", "code", "name", "lat", "lng", "duct_type", "status", "remark"),
            List.of("code", "name", "duct_type", "status", "remark"));
        registerGis("cable-paths", "cable_paths",
            List.of("campus_id", "code", "name", "path_json", "path_type", "status"),
            List.of("code", "name", "path_type", "status"));
        registerGis("optical-cables", "optical_cables",
            List.of("code", "name", "start_building_id", "end_building_id", "cable_path_id", "capacity", "used_cores", "status", "remark"),
            List.of("code", "name", "status", "remark"));
        registerGis("fiber-cores", "fiber_cores",
            List.of("optical_cable_id", "core_no", "status", "remark"),
            List.of("status", "remark"));
        registerGis("fiber-core-bindings", "fiber_core_bindings",
            List.of("fiber_core_id", "static_link_id", "link_code", "business_name"),
            List.of("link_code", "business_name"));
        registerGis("gis-layers", "gis_layers",
            List.of("campus_id", "floor_id", "layer_code", "layer_name", "layer_type", "geometry_type", "source_type", "visible", "editable", "z_index", "style_json"),
            List.of("layer_code", "layer_name", "layer_type", "geometry_type", "source_type", "style_json"));
        registerGis("gis-features", "gis_features",
            List.of("layer_id", "feature_code", "feature_name", "feature_type", "geometry_json", "properties_json", "source_entity_id", "source_entity_type"),
            List.of("feature_code", "feature_name", "feature_type", "geometry_json", "properties_json", "source_entity_type"));
        registerGis("cad-import-jobs", "cad_import_jobs",
            List.of("job_no", "file_name", "file_type", "storage_url", "status", "target_type", "target_id", "selected_layers_json", "calibration_json", "result_summary_json", "error_message", "operator_name"),
            List.of("job_no", "file_name", "file_type", "status", "target_type", "operator_name"));
        registerGis("cad-import-layers", "cad_import_layers",
            List.of("job_id", "cad_layer_name", "entity_count", "entity_types_json", "bounds_json", "selected", "target_gis_layer_id"),
            List.of("cad_layer_name", "entity_types_json", "bounds_json"));
        registerGis("cad-import-failures", "cad_import_failures",
            List.of("job_id", "cad_layer_name", "entity_handle", "entity_type", "error_message", "raw_payload"),
            List.of("cad_layer_name", "entity_handle", "entity_type", "error_message", "raw_payload"));

        registerOperations("work-orders", "work_orders",
            List.of("order_no", "title", "source_type", "source_id", "alert_id", "priority", "assignee", "status", "sla_due_at", "close_result"),
            List.of("order_no", "title", "source_type", "priority", "assignee", "status", "close_result"));
        registerOperations("work-order-logs", "work_order_logs",
            List.of("work_order_id", "action", "operator_name", "message"),
            List.of("action", "operator_name", "message"));
        registerOperations("inspection-tasks", "inspection_tasks",
            List.of("task_no", "name", "target_type", "target_id", "assignee", "schedule_rule", "status"),
            List.of("task_no", "name", "target_type", "assignee", "schedule_rule", "status"));
        registerOperations("inspection-records", "inspection_records",
            List.of("task_id", "qr_code", "target_type", "target_id", "result", "inspector", "notes", "checked_at"),
            List.of("qr_code", "target_type", "result", "inspector", "notes"));
        registerOperations("inspection-exceptions", "inspection_exceptions",
            List.of("record_id", "title", "severity", "status", "work_order_id"),
            List.of("title", "severity", "status"));
        registerAnalytics("analysis-snapshots", "analysis_snapshots",
            List.of("metric_type", "metric_key", "metric_value", "bucket_time", "payload"),
            List.of("metric_type", "metric_key", "payload"));
        registerAnalytics("capacity-suggestions", "capacity_suggestions",
            List.of("suggestion_type", "title", "content", "severity", "status", "source_type", "source_id"),
            List.of("suggestion_type", "title", "content", "severity", "status", "source_type"));
        registerIntegration("webhooks", "webhook_configs",
            List.of("name", "endpoint_url", "secret", "enabled", "event_types", "retry_policy"),
            List.of("name", "endpoint_url", "event_types", "retry_policy"));
        registerIntegration("webhook-deliveries", "webhook_deliveries",
            List.of("webhook_id", "event_type", "payload", "response_code", "response_body", "retry_count", "status"),
            List.of("event_type", "payload", "response_body", "status"));
        registerIntegration("integration-configs", "integration_configs",
            List.of("integration_type", "name", "endpoint_url", "auth_config", "enabled", "remark"),
            List.of("integration_type", "name", "endpoint_url", "remark"));

        registerNms("customers", "nms_customers",
            List.of("customer_code", "customer_name", "contact_name", "contact_phone", "status", "remark"),
            List.of("customer_code", "customer_name", "contact_name", "contact_phone", "status"));
        registerNms("mib-profiles", "nms_mib_profiles",
            List.of("vendor", "profile_name", "sys_object_id_prefix", "capability_json", "port_status_oids", "mac_table_oids", "lldp_oids", "vct_oids", "status", "remark"),
            List.of("vendor", "profile_name", "sys_object_id_prefix", "status"));
        registerNms("switches", "nms_switches",
            List.of("customer_id", "switch_code", "switch_name", "mgmt_ip", "vendor", "model", "sys_name", "sys_descr", "sys_object_id", "snmp_version", "snmp_community", "snmp_profile_id", "mib_profile_id", "rack_id", "u_position", "online_status", "last_poll_time", "polling_enabled", "remark"),
            List.of("switch_code", "switch_name", "mgmt_ip", "vendor", "model", "sys_name", "online_status"));
        registerNms("switch-ports", "nms_switch_ports",
            List.of("customer_id", "switch_id", "if_index", "if_name", "if_descr", "port_no", "port_type", "admin_status", "oper_status", "speed_mbps", "vlan_id", "lldp_remote", "mac_count", "last_mac", "last_poll_time", "status", "remark"),
            List.of("if_name", "if_descr", "port_no", "port_type", "admin_status", "oper_status", "last_mac", "status"));
        registerNms("patch-panels", "nms_patch_panels",
            List.of("customer_id", "panel_code", "panel_name", "panel_uid", "dtu_id", "rack_id", "device_id", "model_id", "panel_type", "port_count", "u_position", "modbus_address", "chain_position", "online_status", "rs485_status", "last_poll_time", "remark"),
            List.of("panel_code", "panel_name", "panel_uid", "panel_type", "online_status", "rs485_status"));
        registerNms("dtu-rs485-nodes", "nms_dtu_rs485_nodes",
            List.of("customer_id", "dtu_id", "bus_no", "patch_panel_id", "panel_id", "panel_uid", "modbus_address", "chain_position", "cabinet_id", "u_position", "online", "last_poll_time", "status", "remark"),
            List.of("panel_id", "panel_uid", "status"));
        registerNms("patch-panel-ports", "nms_patch_panel_ports",
            List.of("customer_id", "patch_panel_id", "dtu_id", "panel_id", "port_no", "port_label", "expected_jumper_uid", "actual_jumper_uid", "raw_dtu_status", "physical_status", "compliance_status", "active_alarm_type", "alarm_active", "last_event_type", "last_event_id", "last_payload_timestamp", "last_seen_at", "status", "remark"),
            List.of("panel_id", "port_label", "expected_jumper_uid", "actual_jumper_uid", "raw_dtu_status", "physical_status", "compliance_status", "active_alarm_type", "status"));
        registerNms("jumpers", "nms_jumpers",
            List.of("customer_id", "jumper_uid", "jumper_code", "jumper_type", "color", "length_cm", "status", "last_seen_panel_id", "last_seen_port_no", "remark"),
            List.of("jumper_uid", "jumper_code", "jumper_type", "color", "status", "last_seen_panel_id"));
        registerNms("port-relations", "nms_port_relations",
            List.of("customer_id", "relation_code", "info_point_id", "patch_panel_id", "patch_panel_port_id", "switch_id", "switch_port_id", "expected_jumper_uid", "port_role", "mac_policy", "mac_limit", "vlan_id", "relation_status", "last_evaluated_at", "remark"),
            List.of("relation_code", "expected_jumper_uid", "port_role", "mac_policy", "relation_status"));
        registerNms("terminal-macs", "nms_terminal_macs",
            List.of("customer_id", "relation_id", "switch_port_id", "mac_address", "ip_address", "hostname", "department", "owner_name", "baseline", "first_seen_at", "last_seen_at", "status", "remark"),
            List.of("mac_address", "ip_address", "hostname", "department", "owner_name", "status"));
        registerNms("mac-snapshots", "nms_mac_snapshots",
            List.of("customer_id", "switch_id", "switch_port_id", "mac_address", "vlan_id", "snapshot_time", "source"),
            List.of("mac_address", "source"));
        registerNms("mac-events", "nms_mac_events",
            List.of("customer_id", "relation_id", "switch_port_id", "event_type", "mac_address", "previous_switch_port_id", "message", "event_time", "status"),
            List.of("event_type", "mac_address", "message", "status"));
        registerNms("vct-tests", "nms_vct_test_records",
            List.of("customer_id", "switch_id", "switch_port_id", "trigger_type", "pair_status_json", "cable_length_m", "fault_distance_m", "raw_result", "result_status", "tested_by", "test_time"),
            List.of("trigger_type", "result_status", "tested_by"));
        registerNms("operation-logs", "nms_operation_logs",
            List.of("operator_name", "action", "target_type", "target_id", "request_payload", "result_status", "message"),
            List.of("operator_name", "action", "target_type", "target_id", "result_status", "message"));
        registerNms("system-configs", "nms_system_configs",
            List.of("config_key", "config_value", "config_json", "value_type", "encrypted", "remark"),
            List.of("config_key", "config_value", "value_type", "remark"));
        registerNms("alarm-actions", "nms_alarm_actions",
            List.of("alert_id", "action", "operator_name", "message"),
            List.of("action", "operator_name", "message"));
        registerNms("alarm-push-records", "nms_alarm_push_records",
            List.of("alert_id", "push_channel", "target", "payload", "status", "error_message", "pushed_at"),
            List.of("push_channel", "target", "status", "error_message"));
    }

    public CrudResource require(String key) {
        CrudResource resource = resources.get(key);
        if (resource == null) {
            throw new IllegalArgumentException("Unsupported resource: " + key);
        }
        return resource;
    }

    public List<CrudResource> all() {
        return List.copyOf(resources.values());
    }

    private void registerOperations(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("operations", key, tableName, writableColumns, searchableColumns);
    }

    private void registerVisualization(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("visualization", key, tableName, writableColumns, searchableColumns);
    }

    private void registerGis(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("gis", key, tableName, writableColumns, searchableColumns);
    }

    private void registerAnalytics(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("analytics", key, tableName, writableColumns, searchableColumns);
    }

    private void registerIntegration(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("integration", key, tableName, writableColumns, searchableColumns);
    }

    private void registerNms(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("nms", key, tableName, writableColumns, searchableColumns);
    }

    private void register(String domain, String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        resources.put(key, new CrudResource(key, domain, tableName, writableColumns, searchableColumns));
    }
}
