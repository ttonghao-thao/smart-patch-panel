package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Set;
import java.util.regex.Pattern;

public final class MqttProtocolValidator {

    // Some DTUs read the two clocks across a millisecond boundary. Keep the actual poll time.
    public static boolean validPanelPoll(long poll, long timestamp, long now) {
        return poll >= 946684800000L && poll <= now + 30000 && timestamp >= poll - 1;
    }

    /** Highest Modbus slave address a DTU may report (protocol v3 1.2). */
    public static final int MAX_PANEL_ADDRESS = 247;

    // A custom panel_id travels as one MQTT topic level, so these characters cannot be accepted.
    private static final Pattern UNSAFE_PANEL_ID = Pattern.compile("[/+#\\s]");
    private static final Pattern JUMPER_UID = Pattern.compile("^[0-9A-F]{16}$");

    // APPLY_DTU_CONFIG is not part of protocol v3 and is no longer published.
    private static final Set<String> COMMANDS = Set.of(
        "SET_PORT_LED",
        "READ_PANEL_STATUS",
        "QUERY_JUMPER_STATUS",
        "QUERY_ENV_SENSOR",
        "SYNC_PORT_MAPPING",
        "SYNC_ALL_MAPPING",
        "QUERY_DTU_STATUS",
        "OTA_UPGRADE",
        "REBOOT"
    );
    // Kept decodable for replies to commands published before protocol v3.
    private static final Set<String> RESPONSE_COMMANDS = Set.of(
        "SET_PORT_LED",
        "SYNC_PORT_MAPPING",
        "SYNC_ALL_MAPPING",
        "APPLY_DTU_CONFIG",
        "OTA_UPGRADE",
        "REBOOT",
        "BROADCAST_CONFIG"
    );
    private static final Set<String> LED_MODES = Set.of("OFF", "BLINK_RED", "BLINK_GREEN", "BLINK_BLUE");
    private static final Set<String> EVENT_TYPES = Set.of("CONNECT", "DISCONNECT", "MOVE");
    private static final Set<String> ALARM_TYPES = Set.of("ILLEGAL_CONNECT", "ILLEGAL_DISCONNECT");
    private static final Set<String> ALARM_SEVERITIES = Set.of("WARNING", "CRITICAL");
    private static final Set<String> PORT_STATUSES = Set.of("DISCONNECTED", "CONNECTED", "ILLEGAL", "UNKNOWN");
    private static final Set<String> OTA_STATUSES = Set.of("IDLE", "DOWNLOADING", "VERIFYING", "FLASHING", "SUCCESS", "FAILED");
    private static final Set<String> CHECKSUM_TYPES = Set.of("MD5", "SHA1", "SHA256");
    private static final Set<Integer> OTA_ERROR_CODES = Set.of(0, 1021, 1022, 1023, 1024, 1025);
    private static final Set<Integer> RESPONSE_ERROR_CODES = Set.of(
        0, 1001, 1002, 1003, 1004, 1005, 1006, 1007, 1008,
        1011, 1012, 1013, 1014, 1021, 1022, 1023, 1024, 1025, 9999
    );
    // 4g and 5g stay accepted for DTUs that predate protocol v3.
    private static final Set<String> NETWORK_TYPES = Set.of("ethernet", "wifi", "cellular", "4g", "5g");
    private static final Set<String> NETWORK_STATUSES = Set.of("online", "offline", "weak");
    private static final Set<String> RS485_STATUSES = Set.of("normal", "error", "busy");

    private MqttProtocolValidator() {
    }

    static void validateEnvelope(MqttTopic topic, JsonNode root, MqttEnvelope envelope) {
        boolean lwtStatus = topic.kind() == MqttTopic.Kind.DTU_STATUS
            && (!hasText(root, "msg_id") || !root.hasNonNull("timestamp"));
        if (!lwtStatus) {
            requireText(root, "msg_id");
            if (!root.hasNonNull("timestamp")) {
                throw new MqttProtocolException("Missing MQTT field: timestamp");
            }
        }
        String expectedType = expectedType(topic.kind());
        // v3 4.6: the READ_PANEL_STATUS reply is published on the panel status topic as RESPONSE.
        if (topic.kind() == MqttTopic.Kind.PATCH_PANEL_STATUS && "RESPONSE".equals(envelope.type())) {
            expectedType = null;
        }
        if (expectedType != null && !expectedType.equals(envelope.type())) {
            throw new MqttProtocolException("MQTT type " + envelope.type() + " does not match topic kind " + topic.kind() + ", expected " + expectedType);
        }
        if (topic.dtuId() != null && !topic.dtuId().equals(envelope.dtuId())) {
            throw new MqttProtocolException(
                "MQTT dtu_id must exactly match topic dtu_id (case-sensitive): topic="
                    + topic.dtuId() + ", payload=" + envelope.dtuId()
            );
        }
        if (topic.panelId() != null && root.has("payload") && root.get("payload").isObject() && hasText(root.get("payload"), "panel_id")
            && !topic.panelId().equals(root.get("payload").get("panel_id").asText())) {
            throw new MqttProtocolException(
                "MQTT panel_id must exactly match topic panel_id (case-sensitive): topic="
                    + topic.panelId() + ", payload=" + root.get("payload").get("panel_id").asText()
            );
        }
    }

    static String expectedType(MqttTopic.Kind kind) {
        return switch (kind) {
            case DTU_REGISTER -> "REGISTER";
            case DTU_STATUS, PATCH_PANEL_STATUS, JUMPER_STATUS, ENV_SENSOR -> "STATUS";
            case DTU_CONTROL -> "CONTROL";
            case DTU_RESPONSE -> "RESPONSE";
            case PATCH_PANEL_EVENT -> "EVENT";
            case PATCH_PANEL_ALARM -> "ALARM";
            case BROADCAST_DISCOVER -> "DISCOVER";
            case BROADCAST_CONFIG -> "CONFIG";
        };
    }

    private static void validatePosition(JsonNode panel) {
        int position = requireInt(panel, "position");
        if (!panel.get("position").isIntegralNumber()) throw new MqttProtocolException("position must be an integer");
        requireRange("position", position, 1, MAX_PANEL_ADDRESS);
    }

    private static void validateIdentity(JsonNode panel) {
        int address = requireInt(panel, "address");
        if (!panel.get("address").isIntegralNumber()) throw new MqttProtocolException("address must be an integer");
        requireRange("address", address, 1, MAX_PANEL_ADDRESS);
        // v3 1.1: panel_id defaults to PANEL_{dtu_id}_{address}, but a DTU may map custom ids.
        String panelId = requireText(panel, "panel_id");
        if (panelId.length() > 128 || !panelId.equals(panelId.trim()) || UNSAFE_PANEL_ID.matcher(panelId).find()) {
            throw new MqttProtocolException("Invalid MQTT panel_id: " + panelId);
        }
    }

    static void validateRegisterPayload(JsonNode payload, String dtuId) {
        requireText(payload, "firmware_version");
        if (payload.has("discovery_request_id") && !payload.get("discovery_request_id").isNull()) {
            requireText(payload, "discovery_request_id");
        }
        String networkType = requireText(payload, "network_type");
        if (!NETWORK_TYPES.contains(networkType)) {
            throw new MqttProtocolException("Invalid MQTT network_type: " + networkType);
        }
        requireRange("panel_count", requireInt(payload, "panel_count"), 0, MAX_PANEL_ADDRESS);
        long uptime = requireLong(payload, "uptime");
        if (uptime < 0 || uptime >= 1_000_000_000_000L) {
            throw new MqttProtocolException("MQTT uptime must be a non-negative duration in milliseconds, not a Unix timestamp");
        }
        JsonNode panels = requireArray(payload, "panels");
        requireRange("panels.length", panels.size(), 0, MAX_PANEL_ADDRESS);
        for (JsonNode panel : panels) {
            validateIdentity(panel);
            validatePosition(panel);
        }
    }

    static void validateDtuStatusPayload(JsonNode root, JsonNode payload) {
        boolean lwtStatus = !hasText(root, "msg_id") || !root.hasNonNull("timestamp");
        if (lwtStatus) {
            return;
        }
        if (payload != null && payload.hasNonNull("ota_status")) {
            validateOtaStatusPayload(payload);
            return;
        }
        String networkStatus = requireText(payload, "network_status");
        if (!NETWORK_STATUSES.contains(networkStatus)) {
            throw new MqttProtocolException("Invalid MQTT network_status: " + networkStatus);
        }
        if (payload.has("panel_count")) {
            requireRange("panel_count", requireInt(payload, "panel_count"), 0, MAX_PANEL_ADDRESS);
        }
        requireRange("panel_online", requireInt(payload, "panel_online"), 0, MAX_PANEL_ADDRESS);
        requireRange("panel_offline", requireInt(payload, "panel_offline"), 0, MAX_PANEL_ADDRESS);
        requireBoolean(payload, "mqtt_connected");
        String rs485Status = requireText(payload, "rs485_status");
        if (!RS485_STATUSES.contains(rs485Status)) {
            throw new MqttProtocolException("Invalid MQTT rs485_status: " + rs485Status);
        }
        validateOptionalPercentage(payload, "cpu_usage");
        validateOptionalPercentage(payload, "memory_usage");
    }

    static void validatePanelEventPayload(JsonNode payload) {
        requireText(payload, "panel_id");
        requirePortId(payload, "port_id");
        requireText(payload, "event_id");
        String eventType = requireText(payload, "event_type");
        validateEventType(eventType);
        String jumperUid = requiredNullableJumperUid(payload, "jumper_uid");
        String previousJumperUid = requiredNullableJumperUid(payload, "previous_jumper_uid");
        switch (eventType) {
            case "CONNECT" -> {
                if (jumperUid == null || previousJumperUid != null) {
                    throw new MqttProtocolException("MQTT CONNECT event requires jumper_uid and null previous_jumper_uid");
                }
            }
            case "DISCONNECT" -> {
                if (jumperUid != null || previousJumperUid == null) {
                    throw new MqttProtocolException("MQTT DISCONNECT event requires null jumper_uid and previous_jumper_uid");
                }
            }
            case "MOVE" -> {
                if (jumperUid == null || previousJumperUid == null || jumperUid.equals(previousJumperUid)) {
                    throw new MqttProtocolException("MQTT MOVE event requires different jumper_uid and previous_jumper_uid");
                }
            }
            default -> {
            }
        }
    }

    static void validatePanelAlarmPayload(JsonNode payload) {
        requireText(payload, "panel_id");
        requirePortId(payload, "port_id");
        validateAlarmType(requireText(payload, "alarm_type"));
        String severity = requireText(payload, "severity");
        if (!ALARM_SEVERITIES.contains(severity)) {
            throw new MqttProtocolException("Invalid MQTT severity: " + severity);
        }
        String expected = requiredJumperUid(payload, "expected_jumper_uid");
        String actual = requiredNullableJumperUid(payload, "actual_jumper_uid");
        String alarmType = requireText(payload, "alarm_type");
        if ("ILLEGAL_DISCONNECT".equals(alarmType) && actual != null) {
            throw new MqttProtocolException("MQTT ILLEGAL_DISCONNECT alarm requires null actual_jumper_uid");
        }
        if ("ILLEGAL_CONNECT".equals(alarmType) && (actual == null || actual.equals(expected))) {
            throw new MqttProtocolException("MQTT ILLEGAL_CONNECT alarm requires actual_jumper_uid different from expected_jumper_uid");
        }
    }

    static void validatePanelStatusPayload(JsonNode payload, String dtuId) {
        validatePosition(payload);
        validateIdentity(payload);
        requireBoolean(payload, "online");
        requireLong(payload, "last_poll_time");
        requireArray(payload, "ports");
    }

    static void validateJumperStatusPayload(JsonNode payload) {
        JsonNode panels = requireArray(payload, "panels");
        for (JsonNode panel : panels) {
            requireText(panel, "panel_id");
            validatePosition(panel);
            requireArray(panel, "ports");
        }
    }

    static void validateEnvSensorPayload(JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            throw new MqttProtocolException("Invalid MQTT environment sensor payload");
        }
        if (!payload.hasNonNull("sensor_update_time")) {
            return;
        }
        if (!payload.get("sensor_update_time").canConvertToLong()) {
            throw new MqttProtocolException("Invalid MQTT sensor_update_time");
        }
        validateOptionalNumber(payload, "temperature");
        if (payload.hasNonNull("humidity")) {
            validateOptionalNumber(payload, "humidity");
            double humidity = payload.get("humidity").asDouble();
            if (humidity < 0 || humidity > 100) {
                throw new MqttProtocolException("Invalid MQTT humidity: " + humidity);
            }
        }
    }

    static void validateResponsePayload(JsonNode payload) {
        String command = requireText(payload, "command");
        validateResponseCommandName(command);
        validateResponseOutcome(payload, command);
        if ("OTA_UPGRADE".equals(command)) {
            validateOtaResponsePayload(payload);
        }
    }

    // v3 4.6: the READ_PANEL_STATUS reply is published on the panel status topic with type=RESPONSE.
    static void validatePanelStatusResponsePayload(JsonNode payload) {
        String command = requireText(payload, "command");
        if (!"READ_PANEL_STATUS".equals(command)) {
            throw new MqttProtocolException("Unsupported MQTT response command on panel status topic: " + command);
        }
        validateResponseOutcome(payload, command);
    }

    private static void validateResponseOutcome(JsonNode payload, String command) {
        requireText(payload, "original_msg_id");
        requireBoolean(payload, "success");
        requireField(payload, "result");
        requireField(payload, "error_message");
        JsonNode errorCodeNode = payload.get("error_code");
        if (errorCodeNode != null && !errorCodeNode.isNull() && !errorCodeNode.canConvertToInt()) {
            throw new MqttProtocolException("Invalid MQTT error_code");
        }
        // v3 4.6: a failed reply may leave error_code unset; the platform follows success.
        int errorCode = errorCodeNode != null && errorCodeNode.canConvertToInt() ? errorCodeNode.asInt() : 0;
        boolean success = payload.get("success").asBoolean();
        if (!RESPONSE_ERROR_CODES.contains(errorCode)) {
            throw new MqttProtocolException("Undefined MQTT 3.8 error_code: " + errorCode);
        }
        JsonNode result = payload.get("result");
        JsonNode errorMessage = payload.get("error_message");
        // v3 5.2: an idempotently skipped BROADCAST_CONFIG reports success with error_code 1011.
        boolean configSkipped = success && "BROADCAST_CONFIG".equals(command) && errorCode == 1011;
        if (success) {
            if ((errorCode != 0 && !configSkipped) || result == null || !result.isObject()
                || !(errorMessage.isNull() || (configSkipped && errorMessage.isTextual()))) {
                throw new MqttProtocolException("Successful MQTT response requires error_code=0, object result and null error_message");
            }
        } else if (result == null || !(result.isNull() || (result.isObject() && result.isEmpty()))
            || !errorMessage.isTextual() || errorMessage.asText().isBlank()) {
            // v3 3.8: a failed reply carries either null or an empty object as result.
            throw new MqttProtocolException("Failed MQTT response requires error_message and a null or empty result");
        }
    }

    static void validateCommand(String command, String target, JsonNode params) {
        validateCommandName(command);
        switch (command) {
            case "SET_PORT_LED" -> {
                requirePanelTarget(target, command);
                requirePortId(params, "port_id");
                String ledMode = requireText(params, "led_mode");
                if (!LED_MODES.contains(ledMode)) {
                    throw new MqttProtocolException("Invalid MQTT led_mode: " + ledMode);
                }
            }
            case "READ_PANEL_STATUS" -> {
                if (target == null || target.isBlank() || "dtu".equals(target)) {
                    throw new MqttProtocolException("MQTT command READ_PANEL_STATUS target must be panel_id or all");
                }
            }
            case "QUERY_JUMPER_STATUS", "QUERY_ENV_SENSOR", "SYNC_ALL_MAPPING" -> requireExactTarget(target, "all", command);
            case "QUERY_DTU_STATUS", "REBOOT" -> requireExactTarget(target, "dtu", command);
            case "OTA_UPGRADE" -> {
                requireExactTarget(target, "dtu", command);
                validateOtaUpgradeParams(params);
            }
            case "SYNC_PORT_MAPPING" -> {
                requirePanelTarget(target, command);
                requirePortId(params, "port_id");
                outboundJumperUid(params, "jumper_uid");
            }
            default -> {
            }
        }
        if ("SYNC_ALL_MAPPING".equals(command)) {
            JsonNode mappings = requireArray(params, "mappings");
            for (JsonNode mapping : mappings) {
                requireText(mapping, "panel_id");
                requirePortId(mapping, "port_id");
                outboundJumperUid(mapping, "jumper_uid");
            }
        }
    }

    // v3 1.2: the platform may send the full 16 digit UID or the bare 12 digit card number.
    private static String outboundJumperUid(JsonNode node, String field) {
        if (node == null || !node.has(field)) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        String uid = nullableText(node, field);
        if (uid == null) {
            return null;
        }
        if (!JumperUid.isValid(uid)) {
            throw new MqttProtocolException("Invalid MQTT jumper_uid field " + field + ": " + uid);
        }
        return uid;
    }

    private static void validateOtaUpgradeParams(JsonNode params) {
        String firmwareUrl = requireText(params, "firmware_url");
        URI firmwareUri;
        try {
            firmwareUri = URI.create(firmwareUrl);
        } catch (IllegalArgumentException error) {
            throw new MqttProtocolException("Invalid MQTT firmware_url: " + firmwareUrl, error);
        }
        if (!("http".equalsIgnoreCase(firmwareUri.getScheme()) || "https".equalsIgnoreCase(firmwareUri.getScheme()))
            || firmwareUri.getHost() == null || firmwareUri.getHost().isBlank()) {
            throw new MqttProtocolException("Invalid MQTT firmware_url: " + firmwareUrl);
        }
        requireText(params, "firmware_version");
        long fileSize = requireLong(params, "file_size");
        if (fileSize <= 0) {
            throw new MqttProtocolException("Invalid MQTT file_size: " + fileSize);
        }
        String checksum = requireText(params, "checksum");
        String checksumType = requireText(params, "checksum_type");
        if (!CHECKSUM_TYPES.contains(checksumType)) {
            throw new MqttProtocolException("Invalid MQTT checksum_type: " + checksumType);
        }
        int checksumLength = switch (checksumType) {
            case "SHA256" -> 64;
            case "SHA1" -> 40;
            default -> 32;
        };
        if (checksum.length() != checksumLength || !checksum.matches("[0-9a-fA-F]+")) {
            throw new MqttProtocolException("Invalid MQTT checksum for " + checksumType);
        }
        if (params.hasNonNull("force_upgrade") && !params.get("force_upgrade").isBoolean()) {
            throw new MqttProtocolException("Invalid MQTT force_upgrade");
        }
    }

    private static void validateOtaResponsePayload(JsonNode payload) {
        boolean success = payload.get("success").asBoolean();
        int errorCode = payload.get("error_code").asInt();
        if (!OTA_ERROR_CODES.contains(errorCode)) {
            throw new MqttProtocolException("Invalid OTA error_code: " + errorCode);
        }
        if ((success && errorCode != 0) || (!success && errorCode == 0)) {
            throw new MqttProtocolException("OTA success and error_code are inconsistent");
        }
        if (!success) {
            return;
        }
        JsonNode result = payload.get("result");
        if (result == null || !result.isObject()) {
            throw new MqttProtocolException("Invalid OTA result");
        }
        if (result.hasNonNull("firmware_version")) {
            requireText(result, "firmware_version");
        }
        if (result.hasNonNull("ota_status")) {
            String otaStatus = requireText(result, "ota_status");
            if (!OTA_STATUSES.contains(otaStatus)) {
                throw new MqttProtocolException("Invalid MQTT ota_status: " + otaStatus);
            }
        }
        if (result.hasNonNull("restart_required") && !result.get("restart_required").isBoolean()) {
            throw new MqttProtocolException("Invalid MQTT restart_required");
        }
    }

    static String requiredJumperUid(JsonNode node, String field) {
        String uid = requiredNullableJumperUid(node, field);
        if (uid == null) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return uid;
    }

    static String requiredNullableJumperUid(JsonNode node, String field) {
        if (node == null || !node.has(field)) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return nullableJumperUid(node, field);
    }

    static String nullableJumperUid(JsonNode node, String field) {
        String uid = nullableText(node, field);
        if (uid == null || "0000000000000000".equals(uid)) {
            return null;
        }
        if ("UNKNOWN".equalsIgnoreCase(uid) || !JUMPER_UID.matcher(uid).matches()) {
            throw new MqttProtocolException("Invalid MQTT jumper_uid field " + field + ": " + uid);
        }
        return uid;
    }

    static int requirePortId(JsonNode node, String field) {
        int portId = requireInt(node, field);
        if (portId < 1 || portId > 24) {
            throw new MqttProtocolException("Invalid MQTT port_id: " + portId);
        }
        return portId;
    }

    static String requireText(JsonNode node, String field) {
        if (!hasText(node, field)) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return node.get(field).asText();
    }

    record PortSnapshot(String rawStatus, String physicalStatus, String uid, String issue) {
        boolean known() {
            return !"UNKNOWN".equals(physicalStatus);
        }
    }

    // Called only after the envelope and panel identity have passed validation.
    static PortSnapshot portSnapshot(JsonNode port, boolean duplicate) {
        String status = port.path("status").asText("");
        boolean validStatus = PORT_STATUSES.contains(status);
        if (duplicate || !validStatus) {
            return new PortSnapshot("UNKNOWN", "UNKNOWN", null, duplicate ? "DUPLICATE_PORT" : "INVALID_STATUS");
        }
        JsonNode uid = port.path("jumper_uid");
        if (uid.isMissingNode()) {
            return new PortSnapshot(status, "UNKNOWN", null, "MISSING_UID_FIELD");
        }
        if ("UNKNOWN".equals(status) || "DISCONNECTED".equals(status)
            || ("ILLEGAL".equals(status) && uid.isNull())) {
            if (!uid.isNull()) {
                return new PortSnapshot(status, "UNKNOWN", null, "UNEXPECTED_UID");
            }
            // v3 3.5: ILLEGAL without a UID is a successful read of a port whose expected card is absent
            // (illegal unplug). ILLEGAL with a UID is an illegal insert and keeps the card below.
            return new PortSnapshot(status, "ILLEGAL".equals(status) ? "DISCONNECTED" : status, null, null);
        }
        if (!uid.isTextual() || !JUMPER_UID.matcher(uid.textValue()).matches()
            || "0000000000000000".equals(uid.textValue())) {
            return new PortSnapshot(status, "UNKNOWN", null, uid.isNull() ? "NULL_UID" : "INVALID_UID");
        }
        return new PortSnapshot(status, "CONNECTED", uid.textValue(), null);
    }

    private static void validateOtaStatusPayload(JsonNode payload) {
        String otaStatus = requireText(payload, "ota_status");
        if (!OTA_STATUSES.contains(otaStatus)) {
            throw new MqttProtocolException("Invalid MQTT ota_status: " + otaStatus);
        }
        requireText(payload, "firmware_version");
        if (payload.hasNonNull("ota_progress")) {
            int progress = requireInt(payload, "ota_progress");
            if (progress < 0 || progress > 100) {
                throw new MqttProtocolException("Invalid MQTT ota_progress: " + progress);
            }
        }
    }

    public static void validateConfigPayload(JsonNode payload) {
        requireText(payload, "config_version");
        if (payload.hasNonNull("force_apply") && !payload.get("force_apply").isBoolean()) {
            throw new MqttProtocolException("Invalid MQTT config field: force_apply");
        }
        requireField(payload, "items");
        JsonNode items = payload.get("items");
        if (!items.isObject()) {
            throw new MqttProtocolException("Missing MQTT config field: items");
        }
        var fields = items.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            switch (field.getKey()) {
                case "heartbeat_interval" -> requireIntRange("heartbeat_interval", field.getValue(), 10, 3600);
                case "poll_interval_ms" -> requireIntRange("poll_interval_ms", field.getValue(), 100, 10000);
                case "modbus_timeout_ms" -> requireIntRange("modbus_timeout_ms", field.getValue(), 200, 5000);
                case "mqtt_keepalive" -> requireIntRange("mqtt_keepalive", field.getValue(), 10, 300);
                case "event_debounce_ms" -> requireIntRange("event_debounce_ms", field.getValue(), 0, 5000);
                case "alarm_enabled" -> requireBoolean(items, field.getKey());
                default -> throw new MqttProtocolException("Unsupported MQTT config item: " + field.getKey());
            }
        }
    }

    private static void requireIntRange(String key, JsonNode value, int min, int max) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < min || value.asInt() > max) {
            throw new MqttProtocolException("Invalid MQTT config item " + key + ", expected range [" + min + ", " + max + "]");
        }
    }

    private static void validateCommandName(String command) {
        if (!COMMANDS.contains(command)) {
            throw new MqttProtocolException("Unsupported MQTT command: " + command);
        }
    }

    private static void validateResponseCommandName(String command) {
        if (!RESPONSE_COMMANDS.contains(command)) {
            throw new MqttProtocolException("Unsupported MQTT response command: " + command);
        }
    }

    private static void validateEventType(String eventType) {
        if (!EVENT_TYPES.contains(eventType)) {
            throw new MqttProtocolException("Invalid MQTT event_type: " + eventType);
        }
    }

    private static void validateAlarmType(String alarmType) {
        if (!ALARM_TYPES.contains(alarmType)) {
            throw new MqttProtocolException("Invalid MQTT alarm_type: " + alarmType);
        }
    }

    private static void requirePanelTarget(String target, String command) {
        if (target == null || target.isBlank() || "all".equals(target) || "dtu".equals(target)) {
            throw new MqttProtocolException("MQTT command " + command + " target must be panel_id");
        }
    }

    private static void requireExactTarget(String target, String expected, String command) {
        if (!expected.equals(target)) {
            throw new MqttProtocolException("MQTT command " + command + " target must be " + expected);
        }
    }

    private static JsonNode requireArray(JsonNode node, String field) {
        if (node == null || !node.has(field) || !node.get(field).isArray()) {
            throw new MqttProtocolException("Missing MQTT array field: " + field);
        }
        return node.get(field);
    }

    private static void requireField(JsonNode node, String field) {
        if (node == null || !node.has(field)) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
    }

    private static int requireInt(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || !node.get(field).canConvertToInt()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return node.get(field).asInt();
    }

    private static long requireLong(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || !node.get(field).canConvertToLong()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return node.get(field).asLong();
    }

    private static void requireBoolean(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || !node.get(field).isBoolean()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
    }

    private static void requireRange(String field, int value, int min, int max) {
        if (value < min || value > max) {
            throw new MqttProtocolException("Invalid MQTT " + field + ": " + value);
        }
    }

    private static void validateOptionalNumber(JsonNode node, String field) {
        if (node.hasNonNull(field) && !node.get(field).isNumber()) {
            throw new MqttProtocolException("Invalid MQTT " + field);
        }
    }

    private static void validateOptionalPercentage(JsonNode node, String field) {
        if (node.hasNonNull(field)) {
            validateOptionalNumber(node, field);
            double value = node.get(field).asDouble();
            if (value < 0 || value > 100) {
                throw new MqttProtocolException("Invalid MQTT " + field + ": " + value);
            }
        }
    }

    private static boolean hasText(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) && !node.get(field).asText().isBlank();
    }

    private static String nullableText(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asText() : null;
    }
}
