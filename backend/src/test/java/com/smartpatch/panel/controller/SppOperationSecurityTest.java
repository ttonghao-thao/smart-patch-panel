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
        assertWriteRole(NmsSwitchPortalController.class.getMethod("vctTest", Long.class, Principal.class));
        assertWriteRole(NmsVctController.class.getMethod("manualTest", Long.class, Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("analyze", Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("closeEvent", Long.class, Principal.class));
        assertWriteRole(NmsMacMonitorController.class.getMethod("upsertPolicy", java.util.Map.class, Principal.class));
    }

    private void assertWriteRole(java.lang.reflect.Method method) {
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
    }
}
