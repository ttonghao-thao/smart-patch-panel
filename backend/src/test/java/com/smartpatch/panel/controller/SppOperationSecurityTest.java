package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class SppOperationSecurityTest {

    @Test
    void scanSwitchMacAndVctWritesShareTheOperationRoleBoundary() throws Exception {
        assertWriteRole(ScanController.class.getMethod("create", ScanController.ScanRequest.class, Principal.class));
        assertWriteRole(NmsSwitchPortalController.class.getMethod("discover", Long.class, Principal.class));
        assertWriteRole(NmsSwitchPortalController.class.getMethod("poll", Long.class, Principal.class));
        assertWriteRole(NmsSwitchPortalController.class.getMethod("vctTest", Long.class, boolean.class, Principal.class));
        assertWriteRole(NmsVctController.class.getMethod(
            "manualTest", Long.class, Long.class, boolean.class, Principal.class
        ));
        assertWriteRole(NmsVctController.class.getMethod("fromAlert", Long.class, Long.class, boolean.class, Principal.class));
        assertAdminRole(NmsVctController.class.getMethod("saveCliConfig", Long.class, java.util.Map.class, Principal.class));
        assertAdminRole(NmsVctController.class.getMethod("probeHostKey", Long.class, java.util.Map.class));
        assertAdminRole(NmsVctController.class.getMethod("testConnection", Long.class, Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("analyze", Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("closeEvent", Long.class, Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("upsertPolicy", java.util.Map.class, Principal.class));
    }

    private void assertAdminRole(java.lang.reflect.Method method) {
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }

    private void assertWriteRole(java.lang.reflect.Method method) {
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
    }
}
