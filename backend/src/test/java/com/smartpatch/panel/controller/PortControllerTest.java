package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartpatch.panel.mapper.PortMapper;
import com.smartpatch.panel.model.entity.Port;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class PortControllerTest {

    @Test
    void concretePortsCannotBeMutatedThroughGenericCrudApi() throws Exception {
        Method create = PortController.class.getMethod("create", Port.class);
        Method update = PortController.class.getMethod("update", Long.class, Port.class);
        Method delete = PortController.class.getMethod("delete", Long.class);

        assertThat(create.getAnnotation(PreAuthorize.class).value()).isEqualTo("denyAll()");
        assertThat(update.getAnnotation(PreAuthorize.class).value()).isEqualTo("denyAll()");
        assertThat(delete.getAnnotation(PreAuthorize.class).value()).isEqualTo("denyAll()");
    }

    @Test
    void controllerKeepsReadEndpointsForExistingLinkSelectors() {
        PortMapper mapper = org.mockito.Mockito.mock(PortMapper.class);
        PortController controller = new PortController(mapper);

        assertThat(controller).isNotNull();
        assertThat(PortController.class.getAnnotation(PreAuthorize.class).value()).isEqualTo("isAuthenticated()");
    }
}
