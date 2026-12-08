package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.multipart.MultipartFile;

class DeviceModelManagementControllerTest {

    @Test
    void modelWritesRequireAdministratorRoles() throws Exception {
        assertThat(DeviceModelManagementController.class.getAnnotation(PreAuthorize.class).value())
            .isEqualTo("isAuthenticated()");
        assertThat(DeviceModelManagementController.class
            .getMethod("createDraft", Map.class)
            .getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(DeviceModelManagementController.class
            .getMethod("saveConfiguration", Long.class, Map.class)
            .getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(DeviceModelManagementController.class
            .getMethod("savePanelConfiguration", Long.class, Map.class)
            .getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
        assertThat(DeviceModelManagementController.class
            .getMethod("replaceRearImage", Long.class, int.class, MultipartFile.class)
            .getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
        assertThat(DeviceModelManagementController.class
            .getMethod("delete", Long.class)
            .getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }
}
