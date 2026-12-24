package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.mqtt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "RFID_TEST_POSTGRES_URL", matches = ".+")
class DtuConfigTaskPostgresTest {

    @Test
    void persistsBroadcastConfigEvidenceAcrossTimeoutLateRepliesAndRestartWithoutDirectedRetry() throws Exception {
        var source = new DriverManagerDataSource(System.getenv("RFID_TEST_POSTGRES_URL"),
            System.getenv("RFID_TEST_POSTGRES_USER"), System.getenv("RFID_TEST_POSTGRES_PASSWORD"));
        var jdbc = new JdbcTemplate(source);
        String schema = "dtu_cfg_test_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("create schema " + schema);
        source.setSchema(schema);
        try (var migrations = Files.list(Path.of("src/main/resources/db/final-schema"))) {
            for (var migration : migrations.sorted(java.util.Comparator.comparingInt(path -> Integer.parseInt(path.getFileName().toString().split("__")[0].substring(1)))).toList()) jdbc.execute(Files.readString(migration));
            runScenario(jdbc, new DataSourceTransactionManager(source));
        } finally {
            source.setSchema("public");
            jdbc.execute("drop schema " + schema + " cascade");
        }
    }

    private void runScenario(JdbcTemplate jdbc, DataSourceTransactionManager transactions) throws Exception {
        jdbc.update("""
            insert into dtu_controllers(id,code,name,customer_id) values
                (11,'dtuA','A','CUST'), (12,'dtuB','B','CUST'), (13,'dtuC','C','CUST'),
                (21,'dtuA','Different tenant','OTHER')
            """);
        var mapper = new ObjectMapper();
        var mqtt = mock(MqttClientConfigService.class);
        when(mqtt.current()).thenReturn(new MqttRuntimeConfig(true, "", "", "", "", "spp",
            "", 1, List.of(), 1, 60, true, false));
        when(mqtt.isCustomerAllowed(anyString())).thenReturn(true);
        var submitted = new ArrayDeque<Runnable>();
        var wire = new ArrayList<String>();
        var gatewayFailure = new java.util.concurrent.atomic.AtomicReference<RuntimeException>();
        MqttGateway gateway = (topic, payload, qos, retained) -> {
            assertFalse(retained);
            assertEquals(1, qos);
            assertTrue(jdbc.queryForObject("select count(*) from dtu_config_attempts where status = 'PUBLISHING'",
                Long.class) > 0);
            if (gatewayFailure.get() != null) throw gatewayFailure.getAndSet(null);
            wire.add(topic + " " + payload);
        };
        var broadcast = new MqttBroadcastService(gateway, mqtt, mapper, null, jdbc);
        var commandMqtt = new CommandMqttService(jdbc, gateway, mapper, mqtt);
        var tracker = new MqttStatusCommandTracker(jdbc);
        var dispatcher = new NmsCommandDispatchService(jdbc, mapper, commandMqtt, mqtt, tracker, null);
        var service = new DtuConfigTaskService(jdbc, mapper, transactions, submitted::add, mqtt, broadcast, dispatcher, commandMqtt);
        var inbound = new MqttMessageProcessor(jdbc, null, mapper, new MqttTopicRouter("spp"), mqtt, null, null, tracker, null, null);
        var tx = new TransactionTemplate(transactions);
        var timeout = new MqttCommandTimeoutService(jdbc);

        Map<String, Object> request = Map.of("customer_id", "CUST", "config_version", "cfg-X", "items", Map.of("heartbeat_interval", 30));
        UUID key = UUID.randomUUID();
        long id = number(service.create(request, "admin", key), "id");
        assertEquals(3, number(service.detail(id), "waiting_count"));
        assertEquals(id, number(service.create(request, "admin", key), "id"));
        assertEquals(1, submitted.size());
        assertTrue(wire.isEmpty());
        submitted.remove().run();
        assertEquals(1, wire.size());
        var message = jdbc.queryForObject("select message_id from mqtt_broadcast_operations", String.class);

        jdbc.update("insert into dtu_controllers(id,code,name,customer_id) values (14,'lateRegistration','D','CUST')");
        respond(tx, inbound, mapper, "CUST", "lateRegistration", "BROADCAST_CONFIG", message, "off-snapshot", true, 0, "cfg-X");
        respond(tx, inbound, mapper, "OTHER", "dtuA", "BROADCAST_CONFIG", message, "other-tenant", true, 0, "cfg-X");
        assertEquals(0, number(service.detail(id), "success_count"));
        respond(tx, inbound, mapper, "CUST", "dtuA", "BROADCAST_CONFIG", message, "success", true, 0, "cfg-X");
        respond(tx, inbound, mapper, "CUST", "dtuA", "BROADCAST_CONFIG", message, "success-copy", true, 0, "cfg-X");
        respond(tx, inbound, mapper, "CUST", "dtuB", "BROADCAST_CONFIG", message, "failed", false, 1014, null);
        assertEquals(1, number(service.detail(id), "success_count"));
        assertEquals(1, number(service.detail(id), "failed_count"));
        assertEquals(2, number(broadcast.configStatus(message), "response_count"));

        // v3 5.2: a DTU that already holds the version answers success with error_code 1011 and nothing applied.
        respondSkipped(tx, inbound, mapper, "CUST", "dtuC", message, "idempotent-skip", "cfg-X");
        assertEquals(1, number(service.detail(id), "success_count"));
        assertEquals(3, number(broadcast.configStatus(message), "response_count"));
        assertEquals(Map.of("status", "UNKNOWN", "error_code", 1011), jdbc.queryForMap("""
            select a.status, a.error_code from dtu_config_attempts a
            join dtu_config_task_targets t on t.id = a.target_id
            where t.task_id = ? and t.dtu_code = 'dtuC'
            """, id));

        // Retries resend through APPLY_DTU_CONFIG, which protocol v3 no longer defines.
        var retryClosed = assertThrows(ResponseStatusException.class, () -> service.retryPreview(id, List.of()));
        assertEquals(409, retryClosed.getStatusCode().value());
        var retryRejected = assertThrows(ResponseStatusException.class,
            () -> service.retry(id, Map.of(1L, 1L), false, UUID.randomUUID(), "admin"));
        assertEquals(409, retryRejected.getStatusCode().value());
        assertTrue(submitted.isEmpty());
        assertEquals(1, wire.size());

        respond(tx, inbound, mapper, "CUST", "dtuC", "BROADCAST_CONFIG", message, "original-late", true, 0, "cfg-X");
        assertEquals("PARTIAL_SUCCESS", service.detail(id).get("status"));
        assertEquals(3, number(service.attempts(id, null, 1, 20), "total"));

        var selected = Map.<String, Object>of("customer_id", "CUST", "scope", "SELECTED", "dtu_ids", List.of(12),
            "config_version", "other-version", "items", Map.of("alarm_enabled", true));
        var selectedClosed = assertThrows(ResponseStatusException.class,
            () -> service.create(selected, "admin", UUID.randomUUID()));
        assertEquals(400, selectedClosed.getStatusCode().value());
        var legacyClosed = assertThrows(ResponseStatusException.class,
            () -> service.createLegacy(selected, "admin", UUID.randomUUID()));
        assertEquals(400, legacyClosed.getStatusCode().value());
        assertTrue(submitted.isEmpty());
        assertEquals(1, wire.size());

        // Publish failures of the tenant broadcast keep their distinct device level outcomes.
        gatewayFailure.set(new MqttGateway.PublishRejected("MQTT 未连接"));
        var rejectedRequest = Map.<String, Object>of("customer_id", "CUST", "config_version", "cfg-rejected",
            "items", Map.of("alarm_enabled", true));
        long publishedFailed = number(service.create(rejectedRequest, "admin", UUID.randomUUID()), "id");
        submitted.remove().run();
        assertEquals("FAILED", service.detail(publishedFailed).get("status"));

        gatewayFailure.set(new MqttProtocolException("Transport interrupted"));
        var uncertainRequest = Map.<String, Object>of("customer_id", "CUST", "config_version", "cfg-uncertain",
            "items", Map.of("alarm_enabled", true));
        long uncertain = number(service.create(uncertainRequest, "admin", UUID.randomUUID()), "id");
        submitted.remove().run();
        assertEquals("UNKNOWN", service.detail(uncertain).get("status"));
        var uncertainClosed = assertThrows(ResponseStatusException.class,
            () -> service.retryPreview(uncertain, List.of()));
        assertEquals(409, uncertainClosed.getStatusCode().value());

        var neverStartedRequest = Map.<String, Object>of("customer_id", "CUST", "config_version", "cfg-never-started",
            "items", Map.of("alarm_enabled", true));
        long neverStarted = number(service.create(neverStartedRequest, "admin", UUID.randomUUID()), "id");
        submitted.clear();
        jdbc.update("update dtu_config_attempts set expires_at = now() - interval '1 second' where status = 'PENDING'");
        tx.executeWithoutResult(status -> timeout.markExpiredCommands());
        var restarted = new DtuConfigTaskService(jdbc, mapper, transactions, submitted::add, mqtt, broadcast, dispatcher, commandMqtt);
        assertEquals("FAILED", restarted.detail(neverStarted).get("status"));
        assertTrue(submitted.isEmpty());
        assertEquals(1, wire.size());
    }

    private static void respondSkipped(TransactionTemplate tx, MqttMessageProcessor processor, ObjectMapper mapper,
                                       String tenant, String dtu, String original, String reply, String version) {
        var envelope = mapper.createObjectNode().put("msg_id", reply).put("timestamp", System.currentTimeMillis())
            .put("type", "RESPONSE").put("dtu_id", dtu);
        var payload = envelope.putObject("payload").put("original_msg_id", original).put("command", "BROADCAST_CONFIG")
            .put("success", true).put("error_code", 1011).putNull("error_message");
        var result = payload.putObject("result").put("applied_version", version).put("restart_required", false);
        result.putArray("applied_items");
        tx.executeWithoutResult(status -> processor.process("spp/" + tenant + "/dtu/" + dtu + "/response", envelope.toString()));
    }

    private static long number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    private static void respond(TransactionTemplate tx, MqttMessageProcessor processor, ObjectMapper mapper,
                                String tenant, String dtu, String command, String original, String reply,
                                boolean success, int code, String version) {
        var envelope = mapper.createObjectNode().put("msg_id", reply).put("timestamp", System.currentTimeMillis())
            .put("type", "RESPONSE").put("dtu_id", dtu);
        var payload = envelope.putObject("payload").put("original_msg_id", original).put("command", command)
            .put("success", success).put("error_code", code);
        if (success) {
            payload.putNull("error_message");
            payload.putObject("result").put("applied_version", version);
        } else {
            payload.put("error_message", "配置写入失败");
            payload.putNull("result");
        }
        tx.executeWithoutResult(status -> processor.process("spp/" + tenant + "/dtu/" + dtu + "/response", envelope.toString()));
    }
}
