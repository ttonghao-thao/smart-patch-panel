package com.smartpatch.panel.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ResourceRegistryTest {

    @Test
    void removedLegacyStaticLinkCrudIsNotRegistered() {
        ResourceRegistry registry = new ResourceRegistry();

        assertThrows(IllegalArgumentException.class, () -> registry.require("static-links"));
    }

    @Test
    void resolvesMqttClientConfigsToWhitelistedTable() {
        ResourceRegistry registry = new ResourceRegistry();

        CrudResource resource = registry.require("mqtt-configs");

        assertEquals("operations", resource.domain());
        assertEquals("phase2", resource.apiGroup());
        assertEquals("mqtt_client_configs", resource.tableName());
        assertTrue(resource.writableColumns().contains("broker_uri"));
        assertTrue(resource.writableColumns().contains("client_id"));
        assertTrue(resource.sensitiveColumns().contains("password"));
    }

    @Test
    void resolvesPhase3ResourceToWhitelistedTable() {
        ResourceRegistry registry = new ResourceRegistry();

        CrudResource resource = registry.require("work-orders");

        assertEquals("operations", resource.domain());
        assertEquals("phase3", resource.apiGroup());
        assertEquals("work_orders", resource.tableName());
        assertTrue(!resource.mutable());
    }

    @Test
    void removedNmsAdvancedCrudIsNotRegistered() {
        ResourceRegistry registry = new ResourceRegistry();

        assertThrows(IllegalArgumentException.class, () -> registry.require("switches"));
    }

    @Test
    void rejectsUnknownResourceWithPhaseAgnosticMessage() {
        ResourceRegistry registry = new ResourceRegistry();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> registry.require("app_user"));

        assertTrue(exception.getMessage().contains("Unsupported resource"));
    }

    @Test
    void rejectsResourceFromTheWrongGenericApiGroup() {
        ResourceRegistry registry = new ResourceRegistry();

        assertThrows(IllegalArgumentException.class, () -> registry.require("commands", "phase3"));
        assertThrows(IllegalArgumentException.class, () -> registry.require("work-orders", "phase2"));
    }
}
