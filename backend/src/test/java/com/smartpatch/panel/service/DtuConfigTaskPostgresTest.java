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
    void persistsConfigEvidenceAcrossTimeoutRetryAndRestartWithoutResendingSuccess() throws Exception {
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

        jdbc.update("update dtu_config_attempts set expires_at = now() - interval '1 second' where status = 'WAITING_RESPONSE'");
        tx.executeWithoutResult(status -> timeout.markExpiredCommands());
        var partial = service.detail(id);
        assertEquals("PARTIAL_SUCCESS", partial.get("status"));
        assertEquals(1, number(partial, "unknown_count"));
        assertEquals(3, number(partial, "target_count"));

        @SuppressWarnings("unchecked")
        var eligible = (List<Map<String, Object>>) service.retryPreview(id, List.of()).get("targets");
        assertEquals(2, eligible.size());
        assertTrue(eligible.stream().allMatch(row -> Boolean.TRUE.equals(row.get("eligible"))));
        Map<Long, Long> ids = new java.util.HashMap<>();
        eligible.forEach(row -> ids.put(number(row, "id"), number(row, "attempt_id")));
        UUID retryKey = UUID.randomUUID();
        UUID competingKey = UUID.randomUUID();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var firstRetry = pool.submit(() -> {
                start.await();
                return service.retry(id, ids, false, retryKey, "admin").path("accepted").asInt();
            });
            var secondRetry = pool.submit(() -> {
                start.await();
                return service.retry(id, ids, false, competingKey, "another-admin").path("accepted").asInt();
            });
            start.countDown();
            int firstAccepted = firstRetry.get(5, java.util.concurrent.TimeUnit.SECONDS);
            int secondAccepted = secondRetry.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(2, firstAccepted + secondAccepted);
            assertEquals(firstAccepted, service.retry(id, ids, false, retryKey, "admin").path("accepted").asInt());
            assertEquals(secondAccepted, service.retry(id, ids, false, competingKey, "another-admin").path("accepted").asInt());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, submitted.size());

        respond(tx, inbound, mapper, "CUST", "dtuC", "BROADCAST_CONFIG", message, "original-late", true, 0, "cfg-X");
        submitted.remove().run();
        assertEquals(2, wire.size());
        assertTrue(wire.get(1).startsWith("spp/CUST/dtu/dtuB/control "));
        var command = jdbc.queryForObject("select mqtt_msg_id from commands where dtu_code = 'dtuB'", String.class);
        respond(tx, inbound, mapper, "CUST", "dtuB", "APPLY_DTU_CONFIG", command, "retry-success", true, 0, "cfg-X");
        assertEquals("SUCCESS", service.detail(id).get("status"));
        assertEquals(5, number(service.attempts(id, null, 1, 20), "total"));

        var selected = Map.<String, Object>of("customer_id", "CUST", "scope", "SELECTED", "dtu_ids", List.of(12),
            "config_version", "other-version", "items", Map.of("alarm_enabled", true));
        gatewayFailure.set(new MqttGateway.PublishRejected("MQTT 未连接"));
        long publishedFailed = number(service.create(selected, "admin", UUID.randomUUID()), "id");
        submitted.remove().run();
        assertEquals("FAILED", service.detail(publishedFailed).get("status"));

        gatewayFailure.set(new MqttProtocolException("Transport interrupted"));
        long uncertain = number(service.create(selected, "admin", UUID.randomUUID()), "id");
        submitted.remove().run();
        assertEquals("UNKNOWN", service.detail(uncertain).get("status"));
        @SuppressWarnings("unchecked")
        var blocked = (List<Map<String, Object>>) service.retryPreview(publishedFailed, List.of()).get("targets");
        assertEquals(false, blocked.get(0).get("eligible"));

        var force = new java.util.HashMap<>(selected);
        force.put("force_apply", true);
        force.put("config_version", "force-version");
        gatewayFailure.set(new MqttProtocolException("Transport interrupted"));
        long forceUnknown = number(service.create(force, "admin", UUID.randomUUID()), "id");
        submitted.remove().run();
        @SuppressWarnings("unchecked")
        var forceTargets = (List<Map<String, Object>>) service.retryPreview(forceUnknown, List.of()).get("targets");
        assertEquals(false, forceTargets.get(0).get("eligible"));

        var crossTenant = new java.util.HashMap<>(selected);
        crossTenant.put("dtu_ids", List.of(12, 21));
        assertThrows(ResponseStatusException.class, () -> service.create(crossTenant, "admin", UUID.randomUUID()));

        long neverStarted = number(service.create(selected, "admin", UUID.randomUUID()), "id");
        submitted.clear();
        jdbc.update("update dtu_config_attempts set expires_at = now() - interval '1 second' where status = 'PENDING'");
        tx.executeWithoutResult(status -> timeout.markExpiredCommands());
        var restarted = new DtuConfigTaskService(jdbc, mapper, transactions, submitted::add, mqtt, broadcast, dispatcher, commandMqtt);
        assertEquals("FAILED", restarted.detail(neverStarted).get("status"));
        assertTrue(submitted.isEmpty());
        assertEquals(2, wire.size());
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
