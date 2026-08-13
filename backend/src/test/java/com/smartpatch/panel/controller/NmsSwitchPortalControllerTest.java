package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.NmsVctService;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsSwitchPortalControllerTest {

    private final NmsSnmpPollingService pollingService = mock(NmsSnmpPollingService.class);
    private final NmsOperationAuditService auditService = mock(NmsOperationAuditService.class);
    private final NmsSwitchPortalController controller = new NmsSwitchPortalController(
        mock(JdbcTemplate.class), pollingService, mock(NmsVctService.class), auditService
    );

    @Test
    void pollWritesTheActualSwitchOperationAudit() {
        Map<String, Object> result = Map.of("status", "ONLINE", "ports", 24);
        Principal operator = () -> "operator-a";
        when(pollingService.pollSwitch(9L)).thenReturn(result);

        assertThat(controller.poll(9L, operator)).isEqualTo(result);
        verify(auditService).log("operator-a", "SWITCH_SNMP_POLL", "SWITCH", 9L, result, "SUCCESS", "交换机 SNMP 采集完成");
    }
}
