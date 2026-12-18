package com.smartpatch.panel.resource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ResourceRegistry {

    private static final List<String> READ_ONLY_RESOURCES = List.of(
        "export-jobs", "qr-batch-jobs", "dtus", "dtu-heartbeats", "commands", "command-logs",
        "mqtt-messages", "dtu-panels", "dtu-port-states", "dtu-env-readings", "alerts", "alert-events",
        "report-snapshots", "notification-events", "work-orders", "work-order-logs"
    );

    private final Map<String, CrudResource> resources = new LinkedHashMap<>();

    public ResourceRegistry() {
        registerBasicData("device-types", "device_types", List.of("supports_rack", "supports_ports", "supports_ip",
            "category_name", "supports_access", "supports_downstream", "supports_management", "icon_key"));
        registerBasicData("port-types", "port_types", List.of("interface_category", "media"));
        registerBasicData("info-point-types", "info_point_types", List.of("color", "icon_key"));
        registerBasicData("room-types", "room_types", List.of("base_category"));
        registerOperations("export-jobs", "export_jobs",
            List.of("module", "status", "file_name", "file_url", "parameters", "operator_name"),
            List.of("module", "status", "file_name"));
        registerOperations("qr-batch-jobs", "qr_batch_jobs",
            List.of("module", "status", "item_count", "file_name", "operator_name"),
            List.of("module", "status", "file_name"));
        registerOperations("info-point-profiles", "info_point_profiles",
            List.of("info_point_id", "person_name", "phone", "department", "ip_address", "mac_address", "employee_no", "search_text"),
            List.of("person_name", "phone", "department", "ip_address", "mac_address", "employee_no", "search_text"));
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
            List.of("config_name", "broker_uri", "client_id", "username", "root_topic", "customer_id", "status", "remark"),
            List.of("password"));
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
            List.of("brand_id", "model_code", "device_category", "panel_image_url", "port_count", "u_height", "panel_layout", "system_default", "standard_width", "standard_height", "remark"),
            List.of("model_code", "device_category", "panel_layout", "remark"));
        registerOperations("device-model-ports", "device_model_ports",
            List.of("model_id", "port_name", "port_type", "port_order", "row_no", "col_no", "x_percent", "y_percent", "width_percent", "height_percent", "original_width", "original_height", "x_px", "y_px", "width_px", "height_px", "x_ratio", "y_ratio", "width_ratio", "height_ratio", "indicator_x_percent", "indicator_y_percent", "indicator_size_percent", "visual_role"),
            List.of("port_name", "port_type"));
        registerOperations("snmp-profiles", "snmp_profiles",
            List.of("name", "version", "community", "target_range", "status", "remark"),
            List.of("name", "version", "target_range", "status"));
        registerOperations("notification-configs", "notification_configs",
            List.of("config_key", "smtp_host", "smtp_port", "smtp_username", "smtp_password", "smtp_security", "from_address", "enabled", "remark"),
            List.of("config_key", "smtp_host", "from_address", "remark"),
            List.of("smtp_password"));
        registerOperations("notification-events", "notification_events",
            List.of("event_type", "target_user_id", "target_email", "title", "content", "status", "error_message"),
            List.of("event_type", "target_email", "title", "content", "status"));
        registerOperations("help-documents", "help_documents",
            List.of("doc_key", "title", "content", "sort_order"),
            List.of("doc_key", "title", "content"));

        registerVisualization("screen-configs", "screen_configs",
            List.of("config_key", "title", "layout_json", "theme"),
            List.of("config_key", "title", "theme"));

        registerPhase3("work-orders", "work_orders",
            List.of("order_no", "title", "source_type", "source_id", "alert_id", "priority", "assignee", "status", "sla_due_at", "close_result"),
            List.of("order_no", "title", "source_type", "priority", "assignee", "status", "close_result"));
        registerPhase3("work-order-logs", "work_order_logs",
            List.of("work_order_id", "action", "operator_name", "message"),
            List.of("action", "operator_name", "message"));

    }

    public CrudResource require(String key) {
        CrudResource resource = resources.get(key);
        if (resource == null) {
            throw new IllegalArgumentException("Unsupported resource: " + key);
        }
        return resource;
    }

    public CrudResource require(String key, String apiGroup) {
        CrudResource resource = require(key);
        if (!resource.apiGroup().equals(apiGroup)) {
            throw new IllegalArgumentException("Unsupported resource for " + apiGroup + ": " + key);
        }
        return resource;
    }

    public List<CrudResource> all() {
        return List.copyOf(resources.values());
    }

    private void registerBasicData(String key, String table, List<String> attributes) {
        var columns = new java.util.ArrayList<>(List.of("code", "name", "enabled", "sort_order", "remark"));
        columns.addAll(attributes);
        register("basic-data", "system", key, table, columns, List.of("code", "name", "remark"), List.of());
    }

    private void registerOperations(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("phase2", "operations", key, tableName, writableColumns, searchableColumns, List.of());
    }

    private void registerOperations(
        String key,
        String tableName,
        List<String> writableColumns,
        List<String> searchableColumns,
        List<String> sensitiveColumns
    ) {
        register("phase2", "operations", key, tableName, writableColumns, searchableColumns, sensitiveColumns);
    }

    private void registerVisualization(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("phase2", "visualization", key, tableName, writableColumns, searchableColumns, List.of());
    }

    private void registerPhase3(String key, String tableName, List<String> writableColumns, List<String> searchableColumns) {
        register("phase3", "operations", key, tableName, writableColumns, searchableColumns, List.of());
    }

    private void register(
        String apiGroup,
        String domain,
        String key,
        String tableName,
        List<String> writableColumns,
        List<String> searchableColumns,
        List<String> sensitiveColumns
    ) {
        resources.put(key, new CrudResource(
            key,
            apiGroup,
            domain,
            tableName,
            writableColumns,
            searchableColumns,
            sensitiveColumns,
            !READ_ONLY_RESOURCES.contains(key)
        ));
    }
}
