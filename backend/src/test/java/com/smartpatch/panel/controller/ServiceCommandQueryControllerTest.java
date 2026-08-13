package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.ServiceCommandQueryService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

class ServiceCommandQueryControllerTest {

    private final ServiceCommandQueryService service = mock(ServiceCommandQueryService.class);
    private final ServiceCommandQueryController controller = new ServiceCommandQueryController(service);

    @Test
    void delegatesReadOnlyQueryWithLocationAndTimeFilters() {
        when(service.query(org.mockito.ArgumentMatchers.any())).thenReturn(Map.of("records", java.util.List.of(), "total", 0));

        Map<String, Object> result = controller.query(
            2, 50, "DTU-01", "DTU", "QUERY_DTU_STATUS", "success",
            1L, 2L, 3L, 4L, "respondedAt", "2026-08-14 00:00:00", "2026-08-14 23:59:59"
        );

        assertThat(result).containsEntry("total", 0);
        verify(service).query(new ServiceCommandQueryService.QueryRequest(
            2, 50, "DTU-01", "DTU", "QUERY_DTU_STATUS", "success",
            1L, 2L, 3L, 4L, "respondedAt", "2026-08-14 00:00:00", "2026-08-14 23:59:59"
        ));
    }

    @Test
    void keepsServiceCommandQueriesInTheOperationsReadPermissionBoundary() {
        PreAuthorize permission = ServiceCommandQueryController.class.getAnnotation(PreAuthorize.class);

        assertThat(permission).isNotNull();
        assertThat(permission.value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')");
    }
}
