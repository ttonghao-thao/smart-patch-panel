package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class RackTopologyControllerSecurityTest {

    @Test
    void fullMappingPreviewAndPublishRemainAdministratorOnly() throws Exception {
        assertThat(RackTopologyController.class
            .getDeclaredMethod("queryHardware", Long.class, Long.class, Long.class, java.security.Principal.class)
            .getAnnotation(PreAuthorize.class)
            .value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(RackTopologyController.class
            .getDeclaredMethod("previewAllMapping", Long.class, Long.class, Long.class, java.security.Principal.class)
            .getAnnotation(PreAuthorize.class)
            .value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(RackTopologyController.class
            .getDeclaredMethod("syncAllMapping", Long.class, Long.class,
                com.smartpatch.panel.service.NmsMappingSyncService.Confirmation.class, java.security.Principal.class)
            .getAnnotation(PreAuthorize.class)
            .value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }
}
