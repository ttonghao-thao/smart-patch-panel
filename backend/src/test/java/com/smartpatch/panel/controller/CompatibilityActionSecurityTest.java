package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class CompatibilityActionSecurityTest {

    private static final String OPERATIONS_ROLES = "hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')";

    @Test
    void retiredCommandAndHeartbeatActionsRequireOperationsRole() {
        assertThat(CommandActionController.class.getAnnotation(PreAuthorize.class).value()).isEqualTo(OPERATIONS_ROLES);
        assertThat(DtuActionController.class.getAnnotation(PreAuthorize.class).value()).isEqualTo(OPERATIONS_ROLES);
    }

    @Test
    void alarmAliasMutationsRequireOperationsRole() throws Exception {
        assertActionRole("ack");
        assertActionRole("ignore");
        assertActionRole("recover");
    }

    private void assertActionRole(String methodName) throws Exception {
        PreAuthorize permission = AlarmAliasController.class
            .getMethod(methodName, Long.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        assertThat(permission).isNotNull();
        assertThat(permission.value()).isEqualTo(OPERATIONS_ROLES);
    }
}
