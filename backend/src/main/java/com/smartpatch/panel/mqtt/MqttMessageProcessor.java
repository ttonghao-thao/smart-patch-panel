package com.smartpatch.panel.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.phase2.AlertService;
import com.smartpatch.panel.rack.PlannedLinkVerificationService;
import com.smartpatch.panel.service.DeviceManagementService;
import com.smartpatch.panel.service.PortOverviewChanged;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MqttMessageProcessor {

    private final JdbcTemplate jdbcTemplate;
    private final AlertService alertService;
    private final ObjectMapper objectMapper;
    private final MqttTopicRouter topicRouter;
    private final MqttClientConfigService configService;
    private final MqttDiscoveryTracker discoveryTracker;
    private final DeviceManagementService deviceManagementService;
    private final MqttStatusCommandTracker statusCommandTracker;
    private final PlannedLinkVerificationService plannedLinkVerificationService;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Transactional
    public Map<String, Object> process(String topicName, String jsonPayload) {
        MqttTopic topic = topicRouter.parse(topicName);
        if (topic.kind() == MqttTopic.Kind.DTU_CONTROL) {
            throw new MqttProtocolException("Inbound MQTT control topic is not processed by NMS consumer");
        }
        if (topic.customerId() != null && !configService.isCustomerAllowed(topic.customerId())) {
            throw new MqttProtocolException("MQTT customer_id is not allowed by active configuration: " + topic.customerId());
        }
        JsonNode root = parse(jsonPayload);
        MqttEnvelope envelope = envelope(root);
        MqttProtocolValidator.validateEnvelope(topic, root, envelope);
        validatePayload(topic, root, envelope);
        Long registeredDtuId = requiresRegisteredDtu(topic.kind())
            ? dtuDbId(topic.customerId(), envelope.dtuId())
            : null;
        try {
            insertMessage(topicName, topic, envelope, jsonPayload);
        } catch (DuplicateKeyException duplicate) {
            return result(topic, envelope, true);
        }
        switch (topic.kind()) {
            case DTU_REGISTER -> handleRegister(topic, envelope);
            case DTU_STATUS -> handleDtuStatus(topic, envelope, registeredDtuId);
            case PATCH_PANEL_EVENT -> handlePanelEvent(topic, envelope, registeredDtuId);
            case PATCH_PANEL_ALARM -> handlePanelAlarm(topic, envelope, registeredDtuId);
            case PATCH_PANEL_STATUS -> {
                if ("RESPONSE".equals(envelope.type())) {
                    handlePanelStatusResponse(topic, envelope);
                } else {
                    handlePanelStatus(topic, envelope, registeredDtuId);
                }
            }
            case JUMPER_STATUS -> handleJumperStatus(topic, envelope, registeredDtuId);
            case ENV_SENSOR -> handleEnvSensor(envelope, registeredDtuId);
            case DTU_RESPONSE -> handleResponse(topic, envelope);
            default -> {
            }
        }
        return result(topic, envelope, false);
    }

    private boolean requiresRegisteredDtu(MqttTopic.Kind kind) {
        return switch (kind) {
            case DTU_STATUS, DTU_RESPONSE, PATCH_PANEL_EVENT, PATCH_PANEL_ALARM,
                PATCH_PANEL_STATUS, JUMPER_STATUS, ENV_SENSOR -> true;
            default -> false;
        };
    }

    private Map<String, Object> result(MqttTopic topic, MqttEnvelope envelope, boolean duplicate) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("duplicate", duplicate);
        result.put("msgId", envelope.msgId());
        result.put("kind", topic.kind().name());
        result.put("customerId", topic.customerId());
        result.put("dtuId", envelope.dtuId());
        return result;
    }

    private JsonNode parse(String jsonPayload) {
        try {
            return objectMapper.readTree(jsonPayload);
        } catch (JsonProcessingException e) {
            throw new MqttProtocolException("Invalid MQTT JSON payload", e);
        }
    }

    private MqttEnvelope envelope(JsonNode root) {
        String dtuId = requiredText(root, "dtu_id");
        String type = requiredText(root, "type");
        String msgId = root.hasNonNull("msg_id") && !root.get("msg_id").asText().isBlank()
            ? root.get("msg_id").asText()
            : "lwt-" + dtuId + "-" + System.currentTimeMillis();
        Long timestamp = root.hasNonNull("timestamp") ? root.get("timestamp").asLong() : null;
        JsonNode payload = root.has("payload") && root.get("payload").isObject() ? root.get("payload") : objectMapper.createObjectNode();
        return new MqttEnvelope(msgId, timestamp, dtuId, type, payload);
    }

    private void validatePayload(MqttTopic topic, JsonNode root, MqttEnvelope envelope) {
        switch (topic.kind()) {
            case DTU_REGISTER -> MqttProtocolValidator.validateRegisterPayload(envelope.payload(), envelope.dtuId());
            case DTU_STATUS -> MqttProtocolValidator.validateDtuStatusPayload(root, envelope.payload());
            case PATCH_PANEL_EVENT -> MqttProtocolValidator.validatePanelEventPayload(envelope.payload());
            case PATCH_PANEL_ALARM -> MqttProtocolValidator.validatePanelAlarmPayload(envelope.payload());
            case PATCH_PANEL_STATUS -> {
                if ("RESPONSE".equals(envelope.type())) {
                    MqttProtocolValidator.validatePanelStatusResponsePayload(envelope.payload());
                } else {
                    MqttProtocolValidator.validatePanelStatusPayload(envelope.payload(), envelope.dtuId());
                }
            }
            case JUMPER_STATUS -> MqttProtocolValidator.validateJumperStatusPayload(envelope.payload());
            case ENV_SENSOR -> MqttProtocolValidator.validateEnvSensorPayload(envelope.payload());
            case DTU_RESPONSE -> MqttProtocolValidator.validateResponsePayload(envelope.payload());
            default -> {
            }
        }
    }

    private void insertMessage(String topicName, MqttTopic topic, MqttEnvelope envelope, String jsonPayload) {
        jdbcTemplate.update(
            """
            insert into mqtt_messages(topic, msg_id, customer_id, dtu_code, message_type, direction, payload)
            values (?, ?, ?, ?, ?, 'UPLINK', ?::jsonb)
            """,
            topicName,
            envelope.msgId(),
            topic.customerId(),
            envelope.dtuId(),
            envelope.type(),
            jsonPayload
        );
    }

    private void handleRegister(MqttTopic topic, MqttEnvelope envelope) {
        JsonNode payload = envelope.payload();
        String discoveryRequestId = nullableText(payload, "discovery_request_id");
        String recordSource = "MQTT";
        jdbcTemplate.update(
            """
            insert into dtu_controllers(code, customer_id, name, firmware_version, hardware_version, panel_count, network_type, signal_strength, uptime_ms, record_source, discovery_request_id, discovered_at, online_status, alarm_status, mqtt_connected, last_register_at, heartbeat_time, last_online_at, last_presence_at, last_status_timestamp, offline_at, offline_reason, archived, updated_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, case when ?::varchar is null then null else now() end, 'ONLINE', 'NORMAL', true, now(), now(), now(), now(), ?, null, null, false, now())
            on conflict (customer_id, code) do update set
                firmware_version = excluded.firmware_version,
                hardware_version = excluded.hardware_version,
                panel_count = excluded.panel_count,
                network_type = excluded.network_type,
                signal_strength = excluded.signal_strength,
                uptime_ms = excluded.uptime_ms,
                record_source = 'MQTT',
                discovery_request_id = coalesce(excluded.discovery_request_id, dtu_controllers.discovery_request_id),
                discovered_at = case
                    when excluded.discovery_request_id is not null then coalesce(dtu_controllers.discovered_at, now())
                    else dtu_controllers.discovered_at
                end,
                online_status = 'ONLINE',
                alarm_status = 'NORMAL',
                mqtt_connected = true,
                last_register_at = now(),
                last_online_at = now(),
                heartbeat_time = now(),
                last_presence_at = now(),
                last_status_timestamp = excluded.last_status_timestamp,
                offline_at = null,
                offline_reason = null,
                archived = false, monitor_hidden = false,
                panel_summary_ms = null, panel_deficit_ms = null, removed_panel_addresses = '{}',
                updated_at = now()
            """,
            envelope.dtuId(),
            topic.customerId(),
            envelope.dtuId(),
            nullableText(payload, "firmware_version"),
            nullableText(payload, "hardware_version"),
            intValue(payload, "panel_count"),
            nullableText(payload, "network_type"),
            nullableInt(payload, "signal_strength"),
            longValue(payload, "uptime"),
            recordSource,
            discoveryRequestId,
            discoveryRequestId,
            envelope.timestamp()
        );
        Long dtuId = dtuDbId(topic.customerId(), envelope.dtuId());
        Long dtuDeviceId = upsertMqttDevice(topic.customerId(), envelope.dtuId(), "DTU");
        jdbcTemplate.update("update dtu_controllers set device_id = ? where id = ?", dtuDeviceId, dtuId);
        confirmOtaByRegister(dtuId, requiredText(payload, "firmware_version"));
        // REGISTER is a discovery snapshot, not a complete inventory or an unbind command.
        JsonNode panels = payload.get("panels");
        List<Integer> acceptedAddresses = new ArrayList<>();
        List<Integer> acceptedPositions = new ArrayList<>();
        if (panels != null && panels.isArray()) {
            for (JsonNode panel : panels) {
                String panelId = requiredText(panel, "panel_id");
                Integer address = intValue(panel, "address");
                Integer position = intValue(panel, "position");
                if (conflicts(dtuId, panelId, address, null)) continue;
                acceptedAddresses.add(address);
                acceptedPositions.add(position);
                // Keep the original registration snapshot, but preserve newer per-panel evidence.
                if (!jdbcTemplate.queryForList("""
                    select 1 from dtu_panels where dtu_id=? and address=? and active and status_sample_ms>?
                    """, dtuId, address, envelope.timestamp()).isEmpty()) position = null;
                String panelAssetId = panelAssetId(envelope.dtuId(), address);
                Long panelDeviceId = boundPanelDevice(dtuId,address,topic.customerId(),panelAssetId);
                upsertPanel(dtuId, panelDeviceId, panelId, address, position, true, null);
                Long nmsPanelId = upsertNmsPanel(topic.customerId(), dtuId, panelDeviceId, panelId, address, position, true, null);
                deviceManagementService.inheritPanelModel(dtuId, panelDeviceId);
                upsertRs485Node(topic.customerId(), dtuId, nmsPanelId, panelId, address, true, null);
            }
        }
        jdbcTemplate.update("""
            update dtu_controllers set register_addresses=?::integer[], register_positions=?::integer[], register_sample_ms=?,
                register_expected=panel_count, register_reported=? where id=?
            """, acceptedAddresses.toArray(Integer[]::new), acceptedPositions.toArray(Integer[]::new),
                envelope.timestamp(), panels.size(), dtuId);
        if (discoveryRequestId != null) {
            discoveryTracker.recordResponse(discoveryRequestId, topic.customerId(), envelope.dtuId(), envelope.msgId());
        }
        applicationEventPublisher.publishEvent(PortOverviewChanged.dtu("DTU_REGISTER", dtuId, envelope.timestamp()));
    }

    private void handleDtuStatus(MqttTopic topic, MqttEnvelope envelope, Long dtuId) {
        JsonNode payload = envelope.payload();
        String networkStatus = nullableText(payload, "network_status");
        String onlineStatus = dtuOnlineStatus(payload, networkStatus);
        Boolean mqttConnected = payload.hasNonNull("mqtt_connected")
            ? payload.get("mqtt_connected").asBoolean()
            : "ONLINE".equals(onlineStatus);
        // A broker LWT without a timestamp applies in arrival order. Keep the device clock's watermark.
        Long statusTimestamp = envelope.timestamp();
        boolean online = "ONLINE".equals(onlineStatus);
        // 7.4 dtu/{dtu_id}/status 即心跳通道：凡由 DTU 真实上报（信封携带 timestamp）均刷新“最后心跳”，
        // 与在线/离线状态无关；LWT 代理消息（无 timestamp）不视为 DTU 心跳。
        boolean realStatusHeartbeat = statusTimestamp != null;
        Long summary = online && realStatusHeartbeat && !payload.hasNonNull("ota_status")
            && payload.hasNonNull("panel_online") && payload.hasNonNull("panel_offline") ? statusTimestamp : null;
        int updated = jdbcTemplate.update(
            """
            update dtu_controllers
            set online_status = coalesce(?::varchar, online_status),
                heartbeat_time = case when ?::boolean then now() else heartbeat_time end,
                last_online_at = case when ?::varchar = 'ONLINE' then now() else last_online_at end,
                monitor_hidden = case when ? then false else monitor_hidden end,
                panel_count = coalesce(?::integer, panel_count),
                last_presence_at = now(),
                mqtt_connected = coalesce(?::boolean, mqtt_connected),
                rs485_status = coalesce(?::varchar, rs485_status),
                panel_online = case when ?::boolean then coalesce(?::integer, panel_online) else 0 end,
                panel_offline = case when ?::boolean then coalesce(?::integer, panel_offline)
                    else coalesce(panel_count, (select count(*) from dtu_panels p where p.dtu_id = dtu_controllers.id and p.active)) end,
                offline_at = case when ?::boolean then null else now() end,
                offline_reason = case when ?::boolean then null else coalesce(?::varchar, 'STATUS_OFFLINE') end,
                panel_summary_ms = case when ? then coalesce(?::bigint,panel_summary_ms) end,
                panel_deficit_ms = case when not ? then null
                    when ?::bigint is null then panel_deficit_ms
                    when ?::integer = 0 then panel_deficit_ms
                    when panel_online=? and panel_offline=? and online_status='ONLINE'
                      and panel_summary_ms>=?::bigint-180000 then coalesce(panel_deficit_ms,?::bigint)
                    else ?::bigint end,
                last_status_timestamp = coalesce(?::bigint, last_status_timestamp),
                updated_at = now()
            where code = ?
              and customer_id = ?
              and (last_status_timestamp is null or last_status_timestamp <= coalesce(?::bigint, last_status_timestamp))
            """,
            onlineStatus,
            realStatusHeartbeat,
            onlineStatus,
            online,
            realStatusHeartbeat && !payload.hasNonNull("ota_status") ? intValue(payload, "panel_count") : null,
            mqttConnected,
            summary==null ? null : nullableText(payload, "rs485_status"),
            online,
            intValue(payload, "panel_online"),
            online,
            intValue(payload, "panel_offline"),
            online,
            online,
            nullableText(payload, "reason"),
            online, summary, online, summary, intValue(payload,"panel_offline"),
            intValue(payload,"panel_online"), intValue(payload,"panel_offline"), summary, summary, summary,
            statusTimestamp,
            envelope.dtuId(),
            topic.customerId(),
            statusTimestamp
        );
        if (updated == 0) {
            log.debug("DTU STATUS did not advance presence customerId={} dtuId={} msgId={} timestamp={}",
                topic.customerId(), envelope.dtuId(), envelope.msgId(), statusTimestamp);
        }
        if (hasDtuStatusMetric(payload) && envelope.timestamp() != null) {
            jdbcTemplate.update(
                """
                insert into dtu_status_metric_readings(dtu_id, customer_id, cpu_usage, memory_usage, hardware_temperature, network_status, mqtt_connected, rs485_status, panel_online, panel_offline, msg_id, sample_time, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, to_timestamp(? / 1000.0), now())
                """,
                dtuId,
                topic.customerId(),
                nullableDouble(payload, "cpu_usage"),
                nullableDouble(payload, "memory_usage"),
                nullableDouble(payload, "temperature"),
                networkStatus,
                boolValue(payload, "mqtt_connected", "ONLINE".equals(onlineStatus)),
                nullableText(payload, "rs485_status"),
                intValue(payload, "panel_online"),
                intValue(payload, "panel_offline"),
                envelope.msgId(),
                envelope.timestamp()
            );
        }
        statusCommandTracker.complete(dtuId, MqttStatusCommandTracker.DTU_STATUS, null, envelope.msgId());
        applicationEventPublisher.publishEvent(PortOverviewChanged.dtu("DTU_STATUS", dtuId, envelope.timestamp()));
    }

    private boolean hasDtuStatusMetric(JsonNode payload) {
        return payload != null
            && (payload.hasNonNull("cpu_usage") || payload.hasNonNull("memory_usage") || payload.hasNonNull("temperature"));
    }

    private String dtuOnlineStatus(JsonNode payload, String networkStatus) {
        if (payload != null && payload.hasNonNull("online")) {
            return payload.get("online").asBoolean() ? "ONLINE" : "OFFLINE";
        }
        if ("offline".equalsIgnoreCase(networkStatus)) {
            return "OFFLINE";
        }
        return "ONLINE";
    }

    private void handlePanelEvent(MqttTopic topic, MqttEnvelope envelope, Long dtuId) {
        JsonNode payload = envelope.payload();
        String panelId = panelId(topic, payload);
        recordPanelFact(topic, envelope, dtuId, panelId, intValue(payload, "port_id"), "EVENT",
            requiredText(payload, "event_type"), null, null, nullableJumperUid(payload, "jumper_uid"),
            nullableJumperUid(payload, "previous_jumper_uid"), nullableText(payload, "event_id"), null, payload);
        detectSuspectedMove(topic, envelope, dtuId, panelId, payload);
        String status = eventToPortStatus(requiredText(payload, "event_type"));
        upsertPortState(
            dtuId,
            panelId,
            intValue(payload, "port_id"),
            status,
            status,
            nullableJumperUid(payload, "jumper_uid"),
            nullableJumperUid(payload, "previous_jumper_uid"),
            nullableText(payload, "event_id"),
            envelope.timestamp()
        );
        upsertNmsPhysicalPortState(
            topic.customerId(),
            dtuId,
            panelId,
            intValue(payload, "port_id"),
            nullableJumperUid(payload, "jumper_uid"),
            status,
            status,
            requiredText(payload, "event_type"),
            nullableText(payload, "event_id"),
            envelope.timestamp()
        );
        plannedLinkVerificationService.verifyForPanelPort(
            dtuId,
            panelId,
            intValue(payload, "port_id"),
            "MQTT_EVENT"
        );
        recoverAlarmIfCompliant(
            topic.customerId(),
            dtuId,
            panelId,
            intValue(payload, "port_id"),
            nullableJumperUid(payload, "jumper_uid"),
            envelope.timestamp()
        );
        applicationEventPublisher.publishEvent(PortOverviewChanged.panel(
            "PORT_EVENT", dtuId, panelId, List.of(intValue(payload, "port_id")), envelope.timestamp()
        ));
    }

    private void handlePanelAlarm(MqttTopic topic, MqttEnvelope envelope, Long dtuId) {
        JsonNode payload = envelope.payload();
        String panelId = panelId(topic, payload);
        Integer portId = intValue(payload, "port_id");
        String expectedJumperUid = nullableJumperUid(payload, "expected_jumper_uid");
        String actualJumperUid = nullableJumperUid(payload, "actual_jumper_uid");
        String alarmType = requiredText(payload, "alarm_type");
        recordPanelFact(topic, envelope, dtuId, panelId, portId, "ALARM", null, alarmType,
            expectedJumperUid, actualJumperUid, null, null, nullableText(payload, "severity"), payload);
        boolean matchesAppliedMapping = hasAppliedMapping(dtuId, panelId, portId, expectedJumperUid);
        if (matchesAppliedMapping) {
            upsertAlarmPortState(dtuId, panelId, portId, actualJumperUid, alarmType, envelope.timestamp());
            upsertNmsAlarmPortState(topic.customerId(), dtuId, panelId, portId, actualJumperUid, alarmType, envelope.timestamp());
        } else {
            String physicalStatus = actualJumperUid == null ? "DISCONNECTED" : "CONNECTED";
            upsertPortState(dtuId, panelId, portId, physicalStatus, physicalStatus, actualJumperUid, null, null, envelope.timestamp());
            upsertNmsPhysicalPortState(topic.customerId(), dtuId, panelId, portId, actualJumperUid, physicalStatus, physicalStatus, "ALARM_UNAPPLIED", envelope.msgId(), envelope.timestamp());
            log.warn(
                "Ignored MQTT alarm compliance transition without matching applied mapping dtuId={} panelId={} portId={} expectedUid={}",
                dtuId, panelId, portId, expectedJumperUid
            );
        }
        Long patchPanelPortId = jdbcTemplate.queryForObject(
            "select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?",
            Long.class,
            dtuId,
            panelId,
            portId
        );
        String severity = nullableText(payload, "severity");
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("msg_id", envelope.msgId());
        evidence.put("customer_id", topic.customerId());
        evidence.put("dtu_id", envelope.dtuId());
        evidence.put("panel_id", panelId);
        evidence.put("port_id", portId);
        evidence.put("expected_jumper_uid", nullableJumperUid(payload, "expected_jumper_uid"));
        evidence.put("actual_jumper_uid", nullableJumperUid(payload, "actual_jumper_uid"));
        evidence.put("severity", severity);
        evidence.put("payload_timestamp", envelope.timestamp());
        if (matchesAppliedMapping) {
            Map<String, Object> alert = alertService.createAlert(
                alarmType,
                severity == null ? "warning" : severity.toLowerCase(),
                "PATCH_PANEL_PORT",
                patchPanelPortId,
                "配线架端口非法跳线告警",
                nullableText(payload, "description"),
                topic.customerId() + ":" + envelope.dtuId() + ":" + panelId + ":" + portId + ":" + alarmType,
                evidence
            );
            recordEventAlarmCorrelation(alert, topic, dtuId, panelId, portId, envelope.timestamp());
        }
        plannedLinkVerificationService.verifyForPanelPort(dtuId, panelId, portId, "MQTT_ALARM");
        applicationEventPublisher.publishEvent(PortOverviewChanged.panel(
            "PORT_ALARM", dtuId, panelId, List.of(portId), envelope.timestamp()
        ));
    }

    private void handlePanelStatus(MqttTopic topic, MqttEnvelope envelope, Long dtuId) {
        statusCommandTracker.lockDtu(dtuId);
        JsonNode payload = envelope.payload();
        String panelId = requiredText(payload, "panel_id");
        Integer address = intValue(payload, "address");
        Integer position = intValue(payload, "position");
        boolean online = boolValue(payload, "online", true);
        Long lastPollTime = longValue(payload, "last_poll_time");
        if (conflicts(dtuId, panelId, address, envelope.timestamp())) return;
        if (envelope.timestamp()>System.currentTimeMillis()+30000) return;
        if (lastPollTime != null && (lastPollTime < 946684800000L || lastPollTime > envelope.timestamp())) lastPollTime = null;
        String panelAssetId = panelAssetId(envelope.dtuId(), address);
        Long panelDeviceId = boundPanelDevice(dtuId,address,topic.customerId(),panelAssetId);
        if (!jdbcTemplate.queryForList("""
            select 1 from dtu_controllers where id=? and register_sample_ms>?
              and ?=any(register_addresses)
            """, dtuId, envelope.timestamp(), address).isEmpty()) position = null;
        upsertPanel(dtuId, panelDeviceId, panelId, address, position, online, lastPollTime);
        jdbcTemplate.update("""
            update dtu_controllers set removed_panel_addresses=array_remove(removed_panel_addresses,?::integer)
            where id=? and ?::integer=any(removed_panel_addresses)
            """,address,dtuId,address);
        jdbcTemplate.update("""
            update dtu_panels set status_sample_ms = ?, status_received_at = now(),
                offline_since = case when not ? then coalesce(offline_since,now())
                    when to_timestamp(?::bigint / 1000.0)>offline_since then null else offline_since end,
                last_success_at = greatest(last_success_at,to_timestamp(?::bigint / 1000.0))
            where dtu_id = ? and panel_id = ? and active
            """, envelope.timestamp(), online, lastPollTime, lastPollTime, dtuId, panelId);
        Long nmsPanelId = upsertNmsPanel(topic.customerId(), dtuId, panelDeviceId, panelId, address, position, online, lastPollTime);
        deviceManagementService.inheritPanelModel(dtuId, panelDeviceId);
        upsertRs485Node(topic.customerId(), dtuId, nmsPanelId, panelId, address, online, lastPollTime);
        List<Integer> changedPortIds = applyPortSnapshots(topic, envelope, dtuId, panelId,
            payload.get("ports"), lastPollTime, true, "PANEL_STATUS");
        Long commandId = statusCommandTracker.complete(dtuId, MqttStatusCommandTracker.PANEL_STATUS, panelId, envelope.msgId());
        if (commandId != null) {
            plannedLinkVerificationService.completeQuery(commandId, changedPortIds, lastPollTime);
        }
        applicationEventPublisher.publishEvent(PortOverviewChanged.panel(
            "PANEL_STATUS", dtuId, panelId, changedPortIds, envelope.timestamp()
        ));
    }

    // v3 4.6: READ_PANEL_STATUS replies on the panel status topic with type=RESPONSE. Port states
    // and query completion stay driven by STATUS samples; the reply is kept as command evidence.
    private void handlePanelStatusResponse(MqttTopic topic, MqttEnvelope envelope) {
        JsonNode payload = envelope.payload();
        String panelId = panelId(topic, payload);
        boolean success = boolValue(payload, "success", false);
        JsonNode antennaStatus = payload.path("result").path("antenna_status");
        int present = 0;
        if (antennaStatus.isArray()) {
            for (JsonNode antenna : antennaStatus) {
                if (antenna.asInt() == 1) present++;
            }
        }
        String message = "收到 READ_PANEL_STATUS 回包（面板 " + panelId + "）：" + (success
            ? "读取成功，有卡端口 " + present + "/" + (antennaStatus.isArray() ? antennaStatus.size() : 0)
            : "读取失败" + (nullableText(payload, "error_message") == null ? "" : "：" + nullableText(payload, "error_message")));
        List<Map<String, Object>> commands = jdbcTemplate.queryForList(
            """
            select id, status from commands
            where mqtt_msg_id = ? and customer_id = ? and dtu_code = ? and command_type = 'READ_PANEL_STATUS'
            """,
            requiredText(payload, "original_msg_id"),
            topic.customerId(),
            envelope.dtuId()
        );
        for (Map<String, Object> command : commands) {
            jdbcTemplate.update(
                "insert into command_logs(command_id, status, message) values (?, ?, ?)",
                ((Number) command.get("id")).longValue(),
                String.valueOf(command.get("status")),
                message
            );
        }
    }

    private List<Integer> applyPortSnapshots(MqttTopic topic, MqttEnvelope envelope, Long dtuId, String panelId,
                                             JsonNode ports, Long sample, boolean bound, String source) {
        Map<Integer, JsonNode> indexed = new LinkedHashMap<>();
        var duplicates = new java.util.HashSet<Integer>();
        for (JsonNode port : ports) {
            JsonNode id = port.path("port_id");
            if (!id.isIntegralNumber() || !id.canConvertToInt() || id.intValue() < 1 || id.intValue() > 24) {
                log.warn("MQTT invalid port_id skipped dtu={} panel={} msgId={}", envelope.dtuId(), panelId, envelope.msgId());
                continue;
            }
            if (indexed.putIfAbsent(id.intValue(), port) != null) duplicates.add(id.intValue());
        }
        indexed.forEach((id, port) -> {
            var reading = MqttProtocolValidator.portSnapshot(port, duplicates.contains(id));
            if (reading.issue() != null) {
                log.warn("MQTT uncertain port dtu={} panel={} port={} status={} reason={} msgId={}",
                    envelope.dtuId(), panelId, id, reading.rawStatus(), reading.issue(), envelope.msgId());
            }
            recordPanelFact(topic, envelope, dtuId, panelId, id, "STATUS", reading.rawStatus(), null,
                null, reading.uid(), null, null, null, port);
            upsertPortState(dtuId, panelId, id, reading.rawStatus(), reading.physicalStatus(), reading.uid(), null, null, sample);
            if (bound) {
                upsertNmsPhysicalPortState(topic.customerId(), dtuId, panelId, id, reading.uid(), reading.rawStatus(),
                    reading.physicalStatus(), "PANEL_STATUS".equals(source) ? "STATUS" : source, null, sample);
                if (reading.known()) {
                    recoverAlarmIfCompliant(topic.customerId(), dtuId, panelId, id, reading.uid(), sample);
                }
                plannedLinkVerificationService.verifyForPanelPort(dtuId, panelId, id, source);
            }
        });
        return new ArrayList<>(indexed.keySet());
    }

    private void handleJumperStatus(MqttTopic topic, MqttEnvelope envelope, Long dtuId) {
        JsonNode panels = envelope.payload().get("panels");
        if (panels == null || !panels.isArray()) {
            return;
        }
        for (JsonNode panel : panels) {
            String panelId = requiredText(panel, "panel_id");
            PanelBinding binding = refreshJumperStatusPanel(dtuId, panelId);
            if (binding != null) {
                Long nmsPanelId = upsertNmsPanel(topic.customerId(), dtuId, binding.deviceId(), panelId, binding.address(), null, true, null);
                deviceManagementService.inheritPanelModel(dtuId, binding.deviceId());
                upsertRs485Node(topic.customerId(), dtuId, nmsPanelId, panelId, binding.address(), true, null);
            }
            List<Integer> changedPortIds = applyPortSnapshots(topic, envelope, dtuId, panelId,
                panel.get("ports"), envelope.timestamp(), binding != null, "JUMPER_STATUS");
            if (binding != null) {
                applicationEventPublisher.publishEvent(PortOverviewChanged.panel(
                    "JUMPER_STATUS", dtuId, panelId, changedPortIds, envelope.timestamp()
                ));
            }
        }
        statusCommandTracker.complete(dtuId, MqttStatusCommandTracker.JUMPER_STATUS, null, envelope.msgId());
    }

    private void handleEnvSensor(MqttEnvelope envelope, Long dtuId) {
        Long sensorUpdateTime = longValue(envelope.payload(), "sensor_update_time");
        if (sensorUpdateTime == null) {
            log.info(
                "MQTT environment sensor has no sensor_update_time; persistence skipped dtuId={} msgId={}",
                envelope.dtuId(),
                envelope.msgId()
            );
            statusCommandTracker.complete(dtuId, MqttStatusCommandTracker.ENV_SENSOR, null, envelope.msgId());
            return;
        }
        Double temperature = nullableDouble(envelope.payload(), "temperature");
        Double humidity = nullableDouble(envelope.payload(), "humidity");
        jdbcTemplate.update(
            "insert into dtu_env_readings(dtu_id, temperature, humidity, sensor_update_time) values (?, ?, ?, to_timestamp(? / 1000.0))",
            dtuId,
            temperature,
            humidity,
            sensorUpdateTime
        );
        statusCommandTracker.complete(dtuId, MqttStatusCommandTracker.ENV_SENSOR, null, envelope.msgId());
    }

    private void handleResponse(MqttTopic topic, MqttEnvelope envelope) {
        JsonNode payload = envelope.payload();
        boolean success = boolValue(payload, "success", false);
        String commandType = requiredText(payload, "command");
        if ("BROADCAST_CONFIG".equals(commandType)) {
            handleBroadcastConfigResponse(topic, envelope, payload, success);
            return;
        }
        List<Map<String, Object>> commands = jdbcTemplate.queryForList(
            """
            select id, status, responded_at, response_stage
            from commands
            where mqtt_msg_id = ?
              and customer_id = ?
              and dtu_code = ?
              and command_type = ?
            """,
            requiredText(payload, "original_msg_id"),
            topic.customerId(),
            envelope.dtuId(),
            commandType
        );
        if (commands.isEmpty()) {
            log.warn(
                "Ignored MQTT response with mismatched ownership/correlation customerId={} dtuId={} command={} originalMsgId={}",
                topic.customerId(), envelope.dtuId(), commandType, requiredText(payload, "original_msg_id")
            );
            return;
        }
        Map<String, Object> command = commands.get(0);
        Long commandId = ((Number) command.get("id")).longValue();
        boolean otaUpgrade = "OTA_UPGRADE".equals(commandType);
        if ((!otaUpgrade && command.get("responded_at") != null)
            || isTerminalCommandStatus(String.valueOf(command.get("status")))) {
            jdbcTemplate.update(
                "insert into command_logs(command_id, status, message) values (?, 'duplicate_response', ?)",
                commandId,
                "Ignored duplicate MQTT response msg_id=" + envelope.msgId()
            );
            return;
        }
        boolean otaAccepted = otaUpgrade && success;
        boolean otaCompleted = otaUpgrade && success && payload.path("result").path("restart_required").asBoolean(false);
        boolean terminal = !otaUpgrade || !success || otaCompleted;
        String commandStatus = success
            ? (otaCompleted ? "awaiting_restart_confirmation" : (otaUpgrade ? "running" : "success"))
            : "failed";
        String resultMessage = success
            ? (otaCompleted ? "OTA 写入完成，等待 REGISTER 确认新固件" : (otaUpgrade ? "OTA 已接受，正在处理" : "MQTT command success"))
            : nullableText(payload, "error_message");
        int changed = jdbcTemplate.update(
            """
            update commands
            set status = ?,
                responded_at = case when ? then now() else responded_at end,
                accepted_at = case when ? then coalesce(accepted_at, now()) else accepted_at end,
                response_stage = ?,
                last_response_at = now(),
                finished_at = case when ? then now() else finished_at end,
                error_code = ?,
                error_message = ?,
                result_message = ?,
                updated_at = now()
            where id = ?
              and status in ('pending', 'running')
              and responded_at is null
            """,
            commandStatus,
            terminal,
            otaAccepted,
            otaCompleted ? "COMPLETED" : (otaUpgrade && success ? "ACCEPTED" : "COMPLETED"),
            terminal,
            intValue(payload, "error_code"),
            nullableText(payload, "error_message"),
            resultMessage,
            commandId
        );
        if (changed == 0) {
            jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, 'duplicate_response', ?)", commandId,
                "Ignored duplicate MQTT response msg_id=" + envelope.msgId());
            return;
        }
        if (!success) {
            log.warn("MQTT device command failed commandId={} type={} errorCode={}",
                commandId, commandType, intValue(payload, "error_code"));
        }
        jdbcTemplate.update("insert into command_logs(command_id, status, message) values (?, ?, ?)", commandId, commandStatus, resultMessage);
        if ("SYNC_PORT_MAPPING".equals(commandType) || "SYNC_ALL_MAPPING".equals(commandType)) {
            applyMappingResponse(commandId, success, intValue(payload, "error_code"), nullableText(payload, "error_message"));
        }
    }

    private void handleBroadcastConfigResponse(MqttTopic topic, MqttEnvelope envelope, JsonNode payload, boolean success) {
        String originalMsgId = requiredText(payload, "original_msg_id");
        List<Map<String, Object>> operations = jdbcTemplate.queryForList(
            "select id, status, customer_id, expected_count, response_count from mqtt_broadcast_operations where message_id = ?",
            originalMsgId
        );
        if (operations.isEmpty()) {
            log.warn(
                "Ignored MQTT BROADCAST_CONFIG response with unknown originalMsgId={} customerId={} dtuId={}",
                originalMsgId,
                topic.customerId(),
                envelope.dtuId()
            );
            return;
        }
        Map<String, Object> operation = operations.get(0);
        String operationCustomer = String.valueOf(operation.get("customer_id"));
        if (!operationCustomer.isBlank() && !operationCustomer.equals(topic.customerId())) {
            log.warn(
                "Ignored MQTT BROADCAST_CONFIG response with mismatched customerId originalMsgId={} expectedCustomerId={} actualCustomerId={}",
                originalMsgId,
                operationCustomer,
                topic.customerId()
            );
            return;
        }
        Long operationId = ((Number) operation.get("id")).longValue();
        int inserted = jdbcTemplate.update(
            """
            insert into mqtt_broadcast_responses(operation_id, customer_id, dtu_code, response_msg_id, success, error_code, error_message, result)
            values (?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            on conflict (operation_id, customer_id, dtu_code) do nothing
            """,
            operationId,
            topic.customerId(),
            envelope.dtuId(),
            envelope.msgId(),
            success,
            intValue(payload, "error_code"),
            nullableText(payload, "error_message"),
            payload.path("result").toString()
        );
        if (inserted == 0) {
            return;
        }
        // Non-snapshot responders remain in the underlying response table only.
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select 1 from dtu_config_attempts a where a.operation_id = ?)
                and not exists (select 1 from dtu_config_attempts a
                    join dtu_config_task_targets t on t.id = a.target_id
                    where a.operation_id = ? and t.dtu_code = ?)
            """, Boolean.class, operationId, operationId, envelope.dtuId()))) {
            return;
        }
        jdbcTemplate.update(
            """
            update mqtt_broadcast_operations
            set response_count = response_count + 1,
                status = case when expected_count > 0 and response_count + 1 >= expected_count then 'COMPLETED' else status end,
                completed_at = case when expected_count > 0 and response_count + 1 >= expected_count then now() else completed_at end,
                updated_at = now()
            where id = ? and status in ('PUBLISHED', 'PARTIAL_TIMEOUT')
            """,
            operationId
        );
    }

    private boolean isTerminalCommandStatus(String status) {
        return "success".equalsIgnoreCase(status)
            || "failed".equalsIgnoreCase(status)
            || "timeout".equalsIgnoreCase(status)
            || "cancelled".equalsIgnoreCase(status);
    }

    private void applyMappingResponse(Long commandId, boolean success, Integer errorCode, String errorMessage) {
        if (success) {
            jdbcTemplate.update(
                """
                update nms_patch_panel_ports port
                set applied_expected_jumper_uid = target.expected_jumper_uid,
                    applied_mapping_version = target.mapping_version,
                    mapping_applied_at = now(),
                    mapping_sync_status = case when port.pending_mapping_version = target.mapping_version then 'APPLIED' else port.mapping_sync_status end,
                    mapping_last_error_code = case when port.pending_mapping_version = target.mapping_version then null else port.mapping_last_error_code end,
                    mapping_last_error_message = case when port.pending_mapping_version = target.mapping_version then null else port.mapping_last_error_message end,
                    updated_at = now()
                from nms_mapping_sync_targets target
                where target.command_id = ?
                  and target.patch_panel_port_id = port.id
                  and (port.applied_mapping_version is null or port.applied_mapping_version <= target.mapping_version)
                """,
                commandId
            );
        } else {
            jdbcTemplate.update(
                """
                update nms_patch_panel_ports port
                set mapping_sync_status = 'FAILED',
                    mapping_last_error_code = ?,
                    mapping_last_error_message = ?,
                    updated_at = now()
                from nms_mapping_sync_targets target
                where target.command_id = ?
                  and target.patch_panel_port_id = port.id
                  and port.pending_mapping_version = target.mapping_version
                """,
                errorCode,
                errorMessage,
                commandId
            );
        }
    }

    private void confirmOtaByRegister(Long dtuId, String firmwareVersion) {
        var rows = jdbcTemplate.queryForList(
            """
            select latest.id
            from (
                select id,
                       status,
                       published_at,
                       payload::jsonb #>> '{params,firmware_version}' as target_firmware_version
                from commands
                where command_type = 'OTA_UPGRADE'
                  and target_type = 'DTU'
                  and target_id = ?
                order by coalesce(published_at, created_at) desc, id desc
                limit 1
            ) latest
                where latest.published_at is not null
              and latest.status in ('running', 'awaiting_restart_confirmation')
              and latest.target_firmware_version = ?
            """,
            dtuId,
            firmwareVersion
        );
        if (rows.isEmpty()) {
            return;
        }
        Long commandId = ((Number) rows.get(0).get("id")).longValue();
        int updated = jdbcTemplate.update(
            """
            update commands
            set status = 'success',
                finished_at = now(),
                result_message = ?,
                updated_at = now()
            where id = ?
              and status <> 'success'
            """,
            "OTA confirmed by REGISTER firmware_version=" + firmwareVersion,
            commandId
        );
        if (updated > 0) {
            jdbcTemplate.update(
                "insert into command_logs(command_id, status, message) values (?, 'success', ?)",
                commandId,
                "OTA confirmed by REGISTER firmware_version=" + firmwareVersion
            );
        }
    }

    private boolean conflicts(Long dtuId, String panelId, Integer address, Long sample) {
        if (address==null || address<1 || address>MqttProtocolValidator.MAX_PANEL_ADDRESS) return true;
        // Serialize identity decisions with concurrent reports. Retain conflicting observations in the inbox.
        jdbcTemplate.queryForList("select pg_advisory_xact_lock(hashtext(?))", "panel:" + panelId);
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select 1 from dtu_panels where (not active and topology_updated_at is not null and identity_key=?) or active and (
                (panel_id = ? and identity_key <> ?) or
                (identity_key = ? and (panel_id <> ? or status_sample_ms >= ?::bigint))))
            """, Boolean.class, dtuId + ":" + address, panelId, dtuId + ":" + address, dtuId + ":" + address, panelId, sample));
    }

    private void upsertPanel(Long dtuId, Long deviceId, String panelId, int address, Integer position, boolean online, Long lastPollTime) {
        String identityKey = dtuId + ":" + address;
        jdbcTemplate.update(
            """
            insert into dtu_panels(dtu_id, device_id, panel_id, identity_key, address, position, online, active, last_seen_at, updated_at, last_poll_time)
            values (?, ?, ?, ?, ?, ?, ?, true, now(), now(), case when ?::bigint is null then null else to_timestamp(?::bigint / 1000.0) end)
            on conflict (identity_key) do update set
                device_id = coalesce(excluded.device_id, dtu_panels.device_id),
                panel_id = excluded.panel_id,
                address = coalesce(excluded.address, dtu_panels.address),
                position = coalesce(excluded.position, dtu_panels.position),
                online = case when excluded.last_poll_time is null and excluded.online then dtu_panels.online else excluded.online end,
                active = true,
                last_seen_at = now(),
                last_poll_time = greatest(excluded.last_poll_time, dtu_panels.last_poll_time),
                updated_at = now()
            """,
            dtuId,
            deviceId,
            panelId,
            identityKey,
            address,
            position,
            online,
            lastPollTime,
            lastPollTime
        );
    }

    /** Keeps raw protocol evidence queryable without using it to overwrite port state. */
    private void recordPanelFact(
        MqttTopic topic,
        MqttEnvelope envelope,
        Long dtuId,
        String panelId,
        Integer portNo,
        String factType,
        String eventType,
        String alarmType,
        String expectedUid,
        String actualUid,
        String previousUid,
        String eventId,
        String severity,
        JsonNode evidence
    ) {
        jdbcTemplate.update(
            """
            insert into nms_patch_panel_event_facts(
                customer_id, dtu_id, dtu_code, panel_id, port_no, mqtt_msg_id, event_id, fact_type,
                event_type, alarm_type, severity, expected_jumper_uid, actual_jumper_uid,
                previous_jumper_uid, payload_timestamp, evidence_json
            ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            on conflict (mqtt_msg_id, panel_id, port_no, fact_type) do nothing
            """,
            topic.customerId(), dtuId, envelope.dtuId(), panelId, portNo, envelope.msgId(), eventId, factType,
            eventType, alarmType, severity, expectedUid, actualUid, previousUid, envelope.timestamp(), evidence.toString()
        );
    }

    /**
     * Correlation is deliberately evidence-only: DTU facts remain immutable and
     * a missing paired EVENT never changes the ALARM's business meaning.
     */
    private void recordEventAlarmCorrelation(
        Map<String, Object> alert,
        MqttTopic topic,
        Long dtuId,
        String panelId,
        Integer portNo,
        Long payloadTimestamp
    ) {
        if (alert == null || !(alert.get("id") instanceof Number alertId) || payloadTimestamp == null) return;
        List<Map<String, Object>> facts = jdbcTemplate.queryForList(
            """
            select id, fact_type, mqtt_msg_id, payload_timestamp
            from nms_patch_panel_event_facts
            where customer_id = ? and dtu_id = ? and panel_id = ? and port_no = ?
              and fact_type in ('EVENT', 'ALARM')
              and payload_timestamp between ? and ?
            order by payload_timestamp asc, id asc
            """,
            topic.customerId(), dtuId, panelId, portNo, payloadTimestamp - 120_000L, payloadTimestamp + 120_000L
        );
        boolean hasEvent = facts.stream().anyMatch(row -> "EVENT".equals(row.get("fact_type")));
        boolean hasAlarm = facts.stream().anyMatch(row -> "ALARM".equals(row.get("fact_type")));
        if (!hasEvent || !hasAlarm) return;
        Long hitId = jdbcTemplate.queryForObject(
            """
            insert into nms_alert_rule_hits(alert_id, rule_code, window_started_at, window_ended_at, reason, evidence_json)
            values (?, 'EVENT_ALARM_CORRELATION', to_timestamp(? / 1000.0), to_timestamp(? / 1000.0), ?, ?::jsonb)
            returning id
            """,
            Long.class,
            alertId.longValue(), payloadTimestamp - 120_000L, payloadTimestamp + 120_000L,
            "同一端口的真实 EVENT 与 ALARM 在 120 秒窗口内关联", "{\"port_no\":" + portNo + "}"
        );
        for (Map<String, Object> fact : facts) {
            jdbcTemplate.update("insert into nms_alert_rule_hit_facts(rule_hit_id, fact_id) values (?, ?) on conflict do nothing",
                hitId, ((Number) fact.get("id")).longValue());
        }
    }

    private void detectSuspectedMove(MqttTopic topic, MqttEnvelope envelope, Long dtuId, String panelId, JsonNode payload) {
        String eventType = requiredText(payload, "event_type");
        String uid = nullableJumperUid(payload, "jumper_uid");
        Integer portNo = intValue(payload, "port_id");
        if (!("CONNECT".equals(eventType) || "MOVE".equals(eventType)) || uid == null || envelope.timestamp() == null) return;
        List<Map<String, Object>> peers = jdbcTemplate.queryForList(
            """
            select port_no, event_type, previous_jumper_uid, actual_jumper_uid
            from nms_patch_panel_event_facts
            where customer_id = ? and dtu_id = ? and panel_id = ? and abs(port_no - ?) = 1
              and fact_type = 'EVENT' and event_type in ('DISCONNECT', 'MOVE')
              and payload_timestamp between ? and ?
              and (? = actual_jumper_uid or ? = previous_jumper_uid)
            order by payload_timestamp desc, id desc limit 1
            """,
            topic.customerId(), dtuId, panelId, portNo, envelope.timestamp() - 120_000L, envelope.timestamp(), uid, uid
        );
        if (peers.isEmpty()) return;
        List<Map<String, Object>> source = jdbcTemplate.queryForList(
            "select id from nms_patch_panel_ports where dtu_id = ? and panel_id = ? and port_no = ?", dtuId, panelId, portNo);
        if (source.isEmpty()) return;
        int peerPortNo = ((Number) peers.get(0).get("port_no")).intValue();
        Long sourceId = ((Number) source.get(0).get("id")).longValue();
        Map<String, Object> evidence = Map.of("uid", uid, "from_port", peerPortNo, "to_port", portNo,
            "window_ms", 120_000L, "mqtt_msg_id", envelope.msgId());
        Map<String, Object> alert = alertService.createAlert("SUSPECTED_MOVE", "warning", "PATCH_PANEL_PORT", sourceId,
            "疑似跳线移动", "同一跳线 UID 在相邻端口短时间内发生移动", topic.customerId() + ":" + envelope.dtuId()
                + ":" + panelId + ":" + uid + ":" + Math.min(peerPortNo, portNo), evidence);
        if (alert != null && alert.get("id") instanceof Number alertId) {
            jdbcTemplate.update("insert into nms_alert_rule_hits(alert_id, rule_code, reason, evidence_json) values (?, 'SUSPECTED_MOVE', ?, ?::jsonb)",
                alertId.longValue(), "同一 UID 在相邻端口的真实 EVENT 中出现", objectMapper.valueToTree(evidence).toString());
        }
    }

    private void upsertPortState(
        Long dtuId,
        String panelId,
        Integer portId,
        String status,
        String physicalStatus,
        String jumperUid,
        String previousJumperUid,
        String eventId,
        Long payloadTimestamp
    ) {
        jdbcTemplate.update(
            """
            insert into dtu_port_states(
                dtu_id, panel_id, port_id, status, jumper_uid, previous_jumper_uid, last_event_id,
                raw_dtu_status, physical_status, physical_payload_timestamp, last_payload_timestamp, last_seen_at, updated_at
            ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())
            on conflict (dtu_id, panel_id, port_id) do update set
                status = excluded.status,
                jumper_uid = excluded.jumper_uid,
                previous_jumper_uid = excluded.previous_jumper_uid,
                last_event_id = coalesce(excluded.last_event_id, dtu_port_states.last_event_id),
                raw_dtu_status = excluded.raw_dtu_status,
                physical_status = excluded.physical_status,
                physical_payload_timestamp = excluded.physical_payload_timestamp,
                last_payload_timestamp = greatest(dtu_port_states.last_payload_timestamp, excluded.last_payload_timestamp),
                last_seen_at = now(),
                updated_at = now()
            where dtu_port_states.physical_payload_timestamp is null
               or excluded.physical_payload_timestamp is null
               or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
            """,
            dtuId, panelId, portId, "UNKNOWN".equals(physicalStatus) ? "UNKNOWN" : status, jumperUid, previousJumperUid, eventId,
            status, physicalStatus, payloadTimestamp, payloadTimestamp
        );
    }

    // Expected and observed UIDs are compared by hardware card number (protocol v3 1.2). An absent
    // card only matches an absent expectation, which is the "no card and no expectation" recovery.
    private static final String UID_MATCHES_EXPECTATION = """
        ( (?::varchar is null and %s is null)
          or (?::varchar is not null and %s is not null
              and upper(right(%s, %d)) = upper(right(?::varchar, %d))) )
        """;

    private boolean hasAppliedMapping(Long dtuId, String panelId, Integer portId, String expectedJumperUid) {
        return jdbcTemplate.queryForList(
            """
            select applied_mapping_version is not null
                   and %s as matches
            from nms_patch_panel_ports
            where dtu_id = ? and panel_id = ? and port_no = ?
            """.formatted(UID_MATCHES_EXPECTATION.formatted(
                "applied_expected_jumper_uid", "applied_expected_jumper_uid",
                "applied_expected_jumper_uid", JumperUid.CARD_DIGITS, JumperUid.CARD_DIGITS)),
            expectedJumperUid,
            expectedJumperUid,
            expectedJumperUid,
            dtuId,
            panelId,
            portId
        ).stream().anyMatch(row -> Boolean.TRUE.equals(row.get("matches")));
    }

    private void recoverAlarmIfCompliant(String customerCode, Long dtuId, String panelId, Integer portId, String actualJumperUid, Long payloadTimestamp) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            select id, applied_expected_jumper_uid
            from nms_patch_panel_ports
            where dtu_id = ? and panel_id = ? and port_no = ? and applied_mapping_version is not null
              and %s
              and alarm_active = true
            """.formatted(UID_MATCHES_EXPECTATION.formatted(
                "applied_expected_jumper_uid", "applied_expected_jumper_uid",
                "applied_expected_jumper_uid", JumperUid.CARD_DIGITS, JumperUid.CARD_DIGITS)),
            dtuId, panelId, portId, actualJumperUid, actualJumperUid, actualJumperUid
        );
        for (Map<String, Object> row : rows) {
            Long portPk = ((Number) row.get("id")).longValue();
            int changed = jdbcTemplate.update(
                """
                update nms_patch_panel_ports
                set compliance_status = 'CORRECT', active_alarm_type = null, alarm_active = false,
                    compliance_payload_timestamp = greatest(compliance_payload_timestamp, ?),
                    alarm_payload_timestamp = greatest(alarm_payload_timestamp, ?), updated_at = now()
                where id = ? and alarm_active = true and physical_payload_timestamp = ?
                  and physical_status in ('CONNECTED','DISCONNECTED')
                  and ( (actual_jumper_uid is null and applied_expected_jumper_uid is null)
                     or (actual_jumper_uid is not null and applied_expected_jumper_uid is not null
                         and upper(right(actual_jumper_uid, 12)) = upper(right(applied_expected_jumper_uid, 12))) )
                  and (alarm_payload_timestamp is null or alarm_payload_timestamp <= ?)
                """,
                payloadTimestamp, payloadTimestamp, portPk, payloadTimestamp, payloadTimestamp
            );
            if (changed == 0) continue;
            jdbcTemplate.update("""
                update dtu_port_states set compliance_status='CORRECT', active_alarm_type=null, alarm_active=false,
                    compliance_payload_timestamp=?, alarm_payload_timestamp=?, updated_at=now()
                where dtu_id=? and panel_id=? and port_id=? and physical_payload_timestamp=?
                  and (alarm_payload_timestamp is null or alarm_payload_timestamp <= ?)
                """, payloadTimestamp, payloadTimestamp, dtuId, panelId, portId, payloadTimestamp, payloadTimestamp);
            List<Map<String, Object>> alerts = jdbcTemplate.queryForList(
                "select id from alerts where source_type = 'PATCH_PANEL_PORT' and source_id = ? and lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING')",
                portPk
            );
            for (Map<String, Object> alert : alerts) {
                alertService.transition(((Number) alert.get("id")).longValue(), "resolve", "recover", "system", "DTU 状态恢复为符合期望映射");
            }
        }
    }

    private void upsertAlarmPortState(Long dtuId, String panelId, Integer portId, String actualJumperUid, String alarmType, Long payloadTimestamp) {
        String physicalStatus = actualJumperUid == null ? "DISCONNECTED" : "CONNECTED";
        jdbcTemplate.update(
            """
            insert into dtu_port_states(
                dtu_id, panel_id, port_id, status, jumper_uid, raw_dtu_status, physical_status,
                compliance_status, active_alarm_type, alarm_active, physical_payload_timestamp,
                compliance_payload_timestamp, alarm_payload_timestamp, last_payload_timestamp, last_seen_at, updated_at
            ) values (?, ?, ?, ?, ?, 'ILLEGAL', ?, ?, ?, true, ?, ?, ?, ?, now(), now())
            on conflict (dtu_id, panel_id, port_id) do update set
                status = case when dtu_port_states.physical_payload_timestamp is null
                                  or excluded.physical_payload_timestamp is null
                                  or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
                              then excluded.status else dtu_port_states.status end,
                jumper_uid = case when dtu_port_states.physical_payload_timestamp is null
                                      or excluded.physical_payload_timestamp is null
                                      or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
                                  then excluded.jumper_uid else dtu_port_states.jumper_uid end,
                raw_dtu_status = case when dtu_port_states.physical_payload_timestamp is null
                                          or excluded.physical_payload_timestamp is null
                                          or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
                                      then excluded.raw_dtu_status else dtu_port_states.raw_dtu_status end,
                physical_status = case when dtu_port_states.physical_payload_timestamp is null
                                           or excluded.physical_payload_timestamp is null
                                           or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
                                       then excluded.physical_status else dtu_port_states.physical_status end,
                physical_payload_timestamp = case when dtu_port_states.physical_payload_timestamp is null
                                                       or excluded.physical_payload_timestamp is null
                                                       or excluded.physical_payload_timestamp > dtu_port_states.physical_payload_timestamp
                                                   then excluded.physical_payload_timestamp else dtu_port_states.physical_payload_timestamp end,
                compliance_status = case when dtu_port_states.compliance_payload_timestamp is null
                                             or excluded.compliance_payload_timestamp is null
                                             or excluded.compliance_payload_timestamp > dtu_port_states.compliance_payload_timestamp
                                         then excluded.compliance_status else dtu_port_states.compliance_status end,
                active_alarm_type = case when dtu_port_states.alarm_payload_timestamp is null
                                             or excluded.alarm_payload_timestamp is null
                                             or excluded.alarm_payload_timestamp > dtu_port_states.alarm_payload_timestamp
                                         then excluded.active_alarm_type else dtu_port_states.active_alarm_type end,
                alarm_active = case when dtu_port_states.alarm_payload_timestamp is null
                                        or excluded.alarm_payload_timestamp is null
                                        or excluded.alarm_payload_timestamp > dtu_port_states.alarm_payload_timestamp
                                    then excluded.alarm_active else dtu_port_states.alarm_active end,
                compliance_payload_timestamp = greatest(dtu_port_states.compliance_payload_timestamp, excluded.compliance_payload_timestamp),
                alarm_payload_timestamp = greatest(dtu_port_states.alarm_payload_timestamp, excluded.alarm_payload_timestamp),
                last_payload_timestamp = greatest(dtu_port_states.last_payload_timestamp, excluded.last_payload_timestamp),
                last_seen_at = now(), updated_at = now()
            """,
            dtuId, panelId, portId, "ILLEGAL", actualJumperUid, physicalStatus, alarmType, alarmType,
            payloadTimestamp, payloadTimestamp, payloadTimestamp, payloadTimestamp
        );
    }

    private Long upsertNmsPanel(String customerCode, Long dtuId, Long deviceId, String panelId, Integer address, Integer position, boolean online, Long lastPollTime) {
        Long customerId = customerDbId(customerCode);
        return jdbcTemplate.queryForObject(
            """
            insert into nms_patch_panels(customer_id, panel_code, panel_name, dtu_id, device_id, port_count, modbus_address, chain_position, online_status, rs485_status, last_poll_time, updated_at)
            values (?, ?, ?, ?, ?, 24, ?, ?, ?, 'UNKNOWN', case when ?::bigint is null then null else to_timestamp(?::bigint / 1000.0) end, now())
            on conflict (panel_code) do update set
                customer_id = coalesce(excluded.customer_id, nms_patch_panels.customer_id),
                dtu_id = excluded.dtu_id,
                device_id = coalesce(excluded.device_id, nms_patch_panels.device_id),
                modbus_address = coalesce(excluded.modbus_address, nms_patch_panels.modbus_address),
                chain_position = coalesce(excluded.chain_position, nms_patch_panels.chain_position),
                online_status = excluded.online_status,
                last_poll_time = coalesce(excluded.last_poll_time, nms_patch_panels.last_poll_time),
                updated_at = now()
            returning id
            """,
            Long.class,
            customerId,
            panelId,
            panelId,
            dtuId,
            deviceId,
            address,
            position,
            online ? "ONLINE" : "OFFLINE",
            lastPollTime,
            lastPollTime
        );
    }

    private Long boundPanelDevice(Long dtuId,int address,String customerId,String generatedId) {
        // A confirmed migration retains the original asset and its physical links.
        return jdbcTemplate.queryForList("""
            select p.device_id from dtu_panels p join devices d on d.id=p.device_id
            where p.identity_key=? and p.active and d.customer_id is not distinct from ?
            """,Long.class,dtuId+":"+address,customerId).stream().findFirst()
            .orElseGet(() -> upsertMqttDevice(customerId,generatedId,"ELECTRONIC_PATCH_PANEL"));
    }

    private Long upsertMqttDevice(String customerId, String deviceId, String deviceType) {
        return jdbcTemplate.queryForObject(
            """
            insert into devices(device_id, device_type, source_type, customer_id, profile_status, status, created_at, updated_at)
            values (?, ?, 'MQTT', ?, 'PENDING_MODEL', 'ACTIVE', now(), now())
            on conflict (device_id)
            do update set updated_at = now()
            where devices.source_type = 'MQTT'
              and devices.device_type = excluded.device_type
              and devices.customer_id is not distinct from excluded.customer_id
            returning id
            """,
            Long.class,
            deviceId,
            deviceType,
            customerId
        );
    }

    private String panelAssetId(String dtuCode, int address) {
        String readable = "PANEL_" + dtuCode.trim() + "_" + address;
        if (readable.length() <= 32) {
            return readable;
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest((dtuCode.trim() + "\0" + address).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "PANEL_" + java.util.HexFormat.of().formatHex(digest, 0, 13);
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private PanelBinding refreshJumperStatusPanel(Long dtuId, String panelId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
            update dtu_panels
            set online = true, last_seen_at = now(), updated_at = now()
            where active = true and id = (
                select id from dtu_panels
                where dtu_id = ? and panel_id = ? and active = true
                  and address is not null and device_id is not null
                order by last_seen_at desc nulls last, id desc
                limit 1
            )
            returning device_id, address
            """,
            dtuId,
            panelId
        );
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        return new PanelBinding(((Number) row.get("device_id")).longValue(), ((Number) row.get("address")).intValue());
    }

    private record PanelBinding(long deviceId, int address) {}

    private void upsertRs485Node(String customerCode, Long dtuId, Long patchPanelId, String panelId, Integer address, boolean online, Long lastPollTime) {
        jdbcTemplate.update(
            """
            insert into nms_dtu_rs485_nodes(customer_id, dtu_id, bus_no, patch_panel_id, panel_id, modbus_address, chain_position, online, last_poll_time, status, updated_at)
            values (?, ?, 1, ?, ?, ?, null, ?, case when ?::bigint is null then null else to_timestamp(?::bigint / 1000.0) end, ?, now())
            on conflict (dtu_id, bus_no, panel_id) do update set
                customer_id = coalesce(excluded.customer_id, nms_dtu_rs485_nodes.customer_id),
                patch_panel_id = coalesce(excluded.patch_panel_id, nms_dtu_rs485_nodes.patch_panel_id),
                modbus_address = coalesce(excluded.modbus_address, nms_dtu_rs485_nodes.modbus_address),
                online = excluded.online,
                last_poll_time = coalesce(excluded.last_poll_time, nms_dtu_rs485_nodes.last_poll_time),
                status = excluded.status,
                updated_at = now()
            """,
            customerDbId(customerCode),
            dtuId,
            patchPanelId,
            panelId,
            address,
            online,
            lastPollTime,
            lastPollTime,
            online ? "ONLINE" : "OFFLINE"
        );
    }

    private void upsertNmsPhysicalPortState(
        String customerCode,
        Long dtuId,
        String panelId,
        Integer portNo,
        String jumperUid,
        String rawStatus,
        String physicalStatus,
        String eventType,
        String eventId,
        Long payloadTimestamp
    ) {
        jdbcTemplate.update(
            """
            insert into nms_patch_panel_ports(customer_id, patch_panel_id, dtu_id, panel_id, port_no, port_label, actual_jumper_uid, raw_dtu_status, physical_status, last_event_type, last_event_id, physical_payload_timestamp, last_payload_timestamp, last_seen_at, status, updated_at)
            values (?, (select id from nms_patch_panels where panel_code = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), ?, now())
            on conflict (panel_id, port_no) do update set
                customer_id = coalesce(excluded.customer_id, nms_patch_panel_ports.customer_id),
                patch_panel_id = coalesce(excluded.patch_panel_id, nms_patch_panel_ports.patch_panel_id),
                dtu_id = excluded.dtu_id,
                actual_jumper_uid = excluded.actual_jumper_uid,
                raw_dtu_status = excluded.raw_dtu_status,
                physical_status = excluded.physical_status,
                last_event_type = excluded.last_event_type,
                last_event_id = coalesce(excluded.last_event_id, nms_patch_panel_ports.last_event_id),
                physical_payload_timestamp = excluded.physical_payload_timestamp,
                last_payload_timestamp = greatest(nms_patch_panel_ports.last_payload_timestamp, excluded.last_payload_timestamp),
                last_seen_at = now(),
                status = excluded.status,
                updated_at = now()
            where nms_patch_panel_ports.physical_payload_timestamp is null
                or excluded.physical_payload_timestamp is null
                or excluded.physical_payload_timestamp > nms_patch_panel_ports.physical_payload_timestamp
            """,
            customerDbId(customerCode),
            panelId,
            dtuId,
            panelId,
            portNo,
            "P" + portNo,
            jumperUid,
            rawStatus,
            physicalStatus,
            eventType,
            eventId,
            payloadTimestamp,
            payloadTimestamp,
            physicalStatus
        );
    }

    private void upsertNmsAlarmPortState(
        String customerCode, Long dtuId, String panelId, Integer portNo, String actualJumperUid, String alarmType, Long payloadTimestamp
    ) {
        String physicalStatus = actualJumperUid == null ? "DISCONNECTED" : "CONNECTED";
        jdbcTemplate.update(
            """
            insert into nms_patch_panel_ports(
                customer_id, patch_panel_id, dtu_id, panel_id, port_no, port_label, actual_jumper_uid,
                raw_dtu_status, physical_status, compliance_status, active_alarm_type, alarm_active,
                physical_payload_timestamp, compliance_payload_timestamp, alarm_payload_timestamp,
                last_payload_timestamp, last_seen_at, status, updated_at
            ) values (?, (select id from nms_patch_panels where panel_code = ?), ?, ?, ?, ?, ?, 'ILLEGAL', ?, ?, ?, true, ?, ?, ?, ?, now(), ?, now())
            on conflict (panel_id, port_no) do update set
                actual_jumper_uid = case when nms_patch_panel_ports.physical_payload_timestamp is null
                                             or excluded.physical_payload_timestamp is null
                                             or excluded.physical_payload_timestamp > nms_patch_panel_ports.physical_payload_timestamp
                                         then excluded.actual_jumper_uid else nms_patch_panel_ports.actual_jumper_uid end,
                raw_dtu_status = case when nms_patch_panel_ports.physical_payload_timestamp is null
                                          or excluded.physical_payload_timestamp is null
                                          or excluded.physical_payload_timestamp > nms_patch_panel_ports.physical_payload_timestamp
                                      then excluded.raw_dtu_status else nms_patch_panel_ports.raw_dtu_status end,
                physical_status = case when nms_patch_panel_ports.physical_payload_timestamp is null
                                           or excluded.physical_payload_timestamp is null
                                           or excluded.physical_payload_timestamp > nms_patch_panel_ports.physical_payload_timestamp
                                       then excluded.physical_status else nms_patch_panel_ports.physical_status end,
                physical_payload_timestamp = case when nms_patch_panel_ports.physical_payload_timestamp is null
                                                       or excluded.physical_payload_timestamp is null
                                                       or excluded.physical_payload_timestamp > nms_patch_panel_ports.physical_payload_timestamp
                                                   then excluded.physical_payload_timestamp else nms_patch_panel_ports.physical_payload_timestamp end,
                compliance_status = case when nms_patch_panel_ports.compliance_payload_timestamp is null
                                             or excluded.compliance_payload_timestamp is null
                                             or excluded.compliance_payload_timestamp > nms_patch_panel_ports.compliance_payload_timestamp
                                         then excluded.compliance_status else nms_patch_panel_ports.compliance_status end,
                active_alarm_type = case when nms_patch_panel_ports.alarm_payload_timestamp is null
                                             or excluded.alarm_payload_timestamp is null
                                             or excluded.alarm_payload_timestamp > nms_patch_panel_ports.alarm_payload_timestamp
                                         then excluded.active_alarm_type else nms_patch_panel_ports.active_alarm_type end,
                alarm_active = case when nms_patch_panel_ports.alarm_payload_timestamp is null
                                        or excluded.alarm_payload_timestamp is null
                                        or excluded.alarm_payload_timestamp > nms_patch_panel_ports.alarm_payload_timestamp
                                    then excluded.alarm_active else nms_patch_panel_ports.alarm_active end,
                compliance_payload_timestamp = greatest(nms_patch_panel_ports.compliance_payload_timestamp, excluded.compliance_payload_timestamp),
                alarm_payload_timestamp = greatest(nms_patch_panel_ports.alarm_payload_timestamp, excluded.alarm_payload_timestamp),
                last_payload_timestamp = greatest(nms_patch_panel_ports.last_payload_timestamp, excluded.last_payload_timestamp),
                last_seen_at = now(),
                status = case when nms_patch_panel_ports.compliance_payload_timestamp is null
                                   or excluded.compliance_payload_timestamp is null
                                   or excluded.compliance_payload_timestamp > nms_patch_panel_ports.compliance_payload_timestamp
                               then excluded.compliance_status else nms_patch_panel_ports.status end,
                updated_at = now()
            """,
            customerDbId(customerCode), panelId, dtuId, panelId, portNo, "P" + portNo, actualJumperUid,
            physicalStatus, alarmType, alarmType, payloadTimestamp, payloadTimestamp, payloadTimestamp,
            payloadTimestamp, alarmType
        );
    }

    private Long customerDbId(String customerCode) {
        String effectiveCode = customerCode == null || customerCode.isBlank() ? "CUST_001" : customerCode;
        return jdbcTemplate.queryForObject(
            """
            insert into nms_customers(customer_code, customer_name, updated_at)
            values (?, ?, now())
            on conflict (customer_code) do update set updated_at = now()
            returning id
            """,
            Long.class,
            effectiveCode,
            effectiveCode
        );
    }

    private String panelId(MqttTopic topic, JsonNode payload) {
        String fromPayload = nullableText(payload, "panel_id");
        return fromPayload == null ? topic.panelId() : fromPayload;
    }

    private Long dtuDbId(String customerId, String dtuCode) {
        try {
            Long id = jdbcTemplate.queryForObject(
                "select id from dtu_controllers where customer_id = ? and code = ?",
                Long.class,
                customerId,
                dtuCode
            );
            if (id == null) {
                throw new UnknownDtuException(customerId, dtuCode);
            }
            return id;
        } catch (EmptyResultDataAccessException error) {
            throw new UnknownDtuException(customerId, dtuCode);
        }
    }

    private String eventToPortStatus(String eventType) {
        return switch (eventType) {
            case "CONNECT", "MOVE" -> "CONNECTED";
            case "DISCONNECT" -> "DISCONNECTED";
            default -> "UNKNOWN";
        };
    }

    private String requiredText(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field) || node.get(field).asText().isBlank()) {
            throw new MqttProtocolException("Missing MQTT field: " + field);
        }
        return node.get(field).asText();
    }

    private String nullableText(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    private String nullableJumperUid(JsonNode node, String field) {
        return MqttProtocolValidator.nullableJumperUid(node, field);
    }

    private Integer nullableInt(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asInt() : null;
    }

    private Integer intValue(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asInt() : null;
    }

    private Long longValue(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asLong() : null;
    }

    private Double nullableDouble(JsonNode node, String field) {
        return node != null && node.hasNonNull(field) ? node.get(field).asDouble() : null;
    }

    private boolean boolValue(JsonNode node, String field, boolean defaultValue) {
        return node != null && node.hasNonNull(field) ? node.get(field).asBoolean() : defaultValue;
    }
}
