package com.smartpatch.panel.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class BootstrapAdminPropertiesTest {

    @Test
    void requiresPasswordWhenBootstrapAdminIsEnabled() {
        BootstrapAdminProperties properties = new BootstrapAdminProperties();
        properties.setPassword("");

        assertThrows(IllegalStateException.class, properties::requiredPassword);
    }

    @Test
    void returnsConfiguredPasswordWhenPresent() {
        BootstrapAdminProperties properties = new BootstrapAdminProperties();
        properties.setPassword("change-me-now");

        assertEquals("change-me-now", properties.requiredPassword());
    }
}
