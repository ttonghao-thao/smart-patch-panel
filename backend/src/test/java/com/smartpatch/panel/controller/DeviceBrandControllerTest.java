package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;

class DeviceBrandControllerTest {

    @Test
    void createRejectsDuplicateBrandCode() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceBrandController controller = new DeviceBrandController(jdbcTemplate);
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_brands where lower(code) = lower(?)",
            Long.class,
            "HUAWEI"
        )).thenReturn(1L);

        assertThatThrownBy(() -> controller.create(
            new DeviceBrandController.DeviceBrandRequest("huawei", "华为", null)
        ))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("品牌编号已存在");
    }

    @Test
    void deleteRejectsBrandReferencedByDeviceModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceBrandController controller = new DeviceBrandController(jdbcTemplate);
        when(jdbcTemplate.queryForList(
            "select id, code, name, remark, created_at, updated_at from device_brands where id = ?",
            3L
        )).thenReturn(List.of(Map.of("id", 3L, "code", "HUAWEI", "name", "华为")));
        when(jdbcTemplate.queryForObject("select count(*) from device_models where brand_id = ?", Long.class, 3L))
            .thenReturn(1L);

        assertThatThrownBy(() -> controller.delete(3L))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("不能删除");
    }

    @Test
    void brandMutationsRequireAdministratorRole() throws Exception {
        for (Method method : List.of(
            DeviceBrandController.class.getMethod("create", DeviceBrandController.DeviceBrandRequest.class),
            DeviceBrandController.class.getMethod("update", Long.class, DeviceBrandController.DeviceBrandRequest.class),
            DeviceBrandController.class.getMethod("delete", Long.class)
        )) {
            assertThat(method.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        }
    }
}
