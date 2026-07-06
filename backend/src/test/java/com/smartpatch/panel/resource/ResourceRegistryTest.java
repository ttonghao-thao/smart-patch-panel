package com.smartpatch.panel.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ResourceRegistryTest {

    @Test
    void resolvesBaseResourceToWhitelistedTable() {
        ResourceRegistry registry = new ResourceRegistry();

        CrudResource resource = registry.require("static-links");

        assertEquals("operations", resource.domain());
        assertEquals("static_links", resource.tableName());
    }

    @Test
    void resolvesMqttClientConfigsToWhitelistedTable() {
        ResourceRegistry registry = new ResourceRegistry();

        CrudResource resource = registry.require("mqtt-configs");

        assertEquals("operations", resource.domain());
        assertEquals("mqtt_client_configs", resource.tableName());
        assertTrue(resource.writableColumns().contains("broker_uri"));
        assertTrue(resource.writableColumns().contains("client_id"));
    }

    @Test
    void resolvesPhase3ResourceToWhitelistedTable() {
        ResourceRegistry registry = new ResourceRegistry();

        CrudResource resource = registry.require("work-orders");

        assertEquals("operations", resource.domain());
        assertEquals("work_orders", resource.tableName());
    }

    @Test
    void rejectsUnknownResourceWithPhaseAgnosticMessage() {
        ResourceRegistry registry = new ResourceRegistry();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> registry.require("app_user"));

        assertTrue(exception.getMessage().contains("Unsupported resource"));
    }
}
