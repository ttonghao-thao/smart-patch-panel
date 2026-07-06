package com.smartpatch.panel.service;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsCorrelationServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsServiceHealthService healthService = org.mockito.Mockito.mock(NmsServiceHealthService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final NmsCorrelationService service = new NmsCorrelationService(jdbcTemplate, healthService, auditService);

    @Test
    void evaluatesSingleRelationFromComputedViewStatus() {
        when(jdbcTemplate.queryForMap("select id, computed_status from nms_relation_status_view where id = ?", 7L))
            .thenReturn(Map.of("id", 7L, "computed_status", "SWITCH_LINK_DOWN"));

        service.evaluateRelation(7L);

        verify(jdbcTemplate).update(
            startsWith("update nms_port_relations"),
            eq("SWITCH_LINK_DOWN"),
            eq(7L)
        );
    }
}
