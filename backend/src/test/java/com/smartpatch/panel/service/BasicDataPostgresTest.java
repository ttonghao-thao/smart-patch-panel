package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;

import com.smartpatch.panel.resource.GenericCrudService;
import com.smartpatch.panel.resource.ResourceRegistry;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "RFID_TEST_POSTGRES_URL", matches = ".+")
class BasicDataPostgresTest {

    @Test
    void migratesEmptyAndHistoricalSchemasAndProtectsCatalogReferences() throws Exception {
        for (boolean historical : new boolean[]{false, true}) {
            verifyMigration(historical);
        }
    }

    @Test
    void allowlistRejectsMarkupUrlsAndUnknownResources() {
        var service = new BasicDataService(null,null,null);
        for (String value : java.util.List.of("https://example.org","../x","<svg/>","<img>","mdi:absent","x".repeat(129))) {
            for (String key : java.util.List.of("iconKey","icon_key")) {
                var error = assertThrows(ResponseStatusException.class, () -> service.create("device-types",
                    Map.of("code","TEST","name","test",key,value)));
                assertEquals(400,error.getStatusCode().value());
            }
        }
    }

    private boolean assetLocked(BasicDataService service, String code) {
        var rows = (java.util.List<?>) service.page("device-types", 1, 10, code).get("records");
        return (Boolean) ((Map<?, ?>) rows.get(0)).get("assetCapabilitiesLocked");
    }

    private void verifyMigration(boolean historical) throws Exception {
        var source = new DriverManagerDataSource(System.getenv("RFID_TEST_POSTGRES_URL"),
            System.getenv("RFID_TEST_POSTGRES_USER"), System.getenv("RFID_TEST_POSTGRES_PASSWORD"));
        var jdbc = new JdbcTemplate(source);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        String schema = "basic_data_test_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("create schema " + schema);
        source.setSchema(schema);
        try {
            if (historical) {
                org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema)
                    .locations("classpath:db/final-schema").target("5").load().migrate();
                jdbc.update("insert into info_points(code,name,service_type) values ('current','current','OldPurpose')");
                jdbc.update("insert into info_points(code, name, point_type) values ('legacy', 'legacy', 'Mixed_Legacy')");
                jdbc.update("insert into ports(port_id,port_name,port_type) values (1,'GE-1','GE')");
                jdbc.update("insert into rooms(code,name,room_type,normal_room,wiring_room) values ('old','old','机房',false,true)");
                jdbc.update("""
                    insert into mqtt_broadcast_operations(message_id, operation_type, customer_id, config_version, payload, expires_at)
                    values ('legacy-1','BROADCAST_CONFIG','LEGACY','V1','{"items":{"heartbeat_interval":60}}',now())
                    """);
                org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema)
                    .locations("classpath:db/final-schema").target("23").load().migrate();
                jdbc.update("update info_point_types set color='#345678' where code='AP'");
                jdbc.update("update info_points set service_type='AP' where code='legacy'");
            }
            org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema)
                .locations("classpath:db/final-schema").load().migrate();
            assertEquals("44", jdbc.queryForObject("select version from flyway_schema_history order by installed_rank desc limit 1", String.class));
            var registry = new ResourceRegistry();
            var service = new BasicDataService(jdbc, registry, new GenericCrudService(jdbc, registry));
            for (String type : java.util.List.of("device-types","info-point-types")) {
                var row = service.options(type).get(0);
                long id = ((Number)row.get("id")).longValue();
                assertNull(row.get("iconKey"));
                service.update(type,id,Map.of("iconKey","mdi:phone"));
                assertEquals("mdi:phone",service.update(type,id,Map.of("name",row.get("name"))).get("iconKey"));
                assertEquals("mdi:phone",service.options(type).get(0).get("iconKey"));
                assertTrue(service.page(type,1,10,"").toString().contains("iconKey=mdi:phone"));
                assertNull(service.update(type,id,java.util.Collections.singletonMap("iconKey",null)).get("iconKey"));
            }
            assertEquals(5, service.options("device-types").size());
            assertTrue(assetLocked(service, "SWITCH"));
            long customId = ((Number) service.create("device-types",
                Map.of("code", "CUSTOM", "name", "自定义设备", "supports_ip", true)).get("id")).longValue();
            assertFalse(assetLocked(service, "CUSTOM"));
            jdbc.update("insert into device_brands(id,code,name) values (9001,'QA','QA')");
            jdbc.update("insert into device_models(brand_id,model_code,device_category,port_count) values (9001,'QA','CUSTOM',1)");
            assertTrue(assetLocked(service, "CUSTOM"));
            assertThrows(ResponseStatusException.class, () ->
                service.update("device-types", customId, Map.of("supports_ip", false)));
            assertEquals(true, service.update("device-types", customId,
                Map.of("supports_management", true)).get("supports_management"));
            assertTrue(jdbc.queryForObject("select builtin and supports_ports and supports_rack and not supports_ip " +
                "from device_types where code='PASSIVE_PATCH_PANEL'", Boolean.class));
            assertTrue(service.options("port-types").stream().anyMatch(row -> "SFP+".equals(row.get("code"))));
            if (historical) {
                assertEquals("#345678", jdbc.queryForObject(
                    "select color from info_points i join info_point_types t on t.code=i.service_type where i.code='legacy'", String.class));
                assertEquals(0, jdbc.queryForObject("select count(*) from info_point_types where code='Mixed_Legacy'", Integer.class));
                assertEquals(1, jdbc.queryForObject("select count(*) from info_point_types where code='OldPurpose'", Integer.class));
                assertEquals("Mixed_Legacy", jdbc.queryForObject("select legacy_point_type from info_points where code = 'legacy'", String.class));
                assertEquals("UNKNOWN", jdbc.queryForObject("select port_purpose from ports where port_name = 'GE-1'", String.class));
                assertEquals("WIRING", jdbc.queryForObject("select classification_code from rooms where code = 'old'", String.class));
                assertEquals(0L, jdbc.queryForObject("select count(*) from dtu_config_task_targets", Long.class));
                assertEquals(1L, jdbc.queryForObject("select count(*) from mqtt_broadcast_operations where message_id = 'legacy-1'", Long.class));
            }
            long type = ((Number) service.create("info-point-types", Map.of("code", "IoT", "name", "物联网")).get("id")).longValue();
            assertThrows(ResponseStatusException.class, () -> service.create("info-point-types", Map.of("code", "iot", "name", "重复")));
            jdbc.update("insert into info_points(code,name,point_type) values ('S1','S1','IOT')");
            assertThrows(ResponseStatusException.class, () -> tx.executeWithoutResult(s -> service.delete("info-point-types", type)));
            tx.executeWithoutResult(s -> service.update("info-point-types", type, Map.of("enabled", false)));
            jdbc.update("update info_points set name = 'edited' where code = 'S1'");
            assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("insert into info_points(code,name,point_type) values ('S2','S2','IOT')"));
            service.create("room-types", Map.of("code", "LAB_CABINET", "name", "实验机房", "base_category", "WIRING"));
            long room = jdbc.queryForObject(
                "insert into rooms(code,name,classification_code) values ('lab','lab','LAB_CABINET') returning id", Long.class);
            assertTrue(jdbc.queryForObject("select wiring_room from rooms where id = ?", Boolean.class, room));
        } finally {
            source.setSchema("public");
            jdbc.execute("drop schema " + schema + " cascade");
        }
    }
}
