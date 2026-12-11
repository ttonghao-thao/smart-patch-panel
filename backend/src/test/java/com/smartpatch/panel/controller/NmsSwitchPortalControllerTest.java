package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.NmsVctService;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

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

    @Test
    void pollReturnsTheSnmpDiagnosticInTheHttp502Body() throws Exception {
        String reason = "SNMP 读取 sysName 未收到响应";
        when(pollingService.pollSwitch(5L)).thenThrow(new NmsSnmpPollingService.CollectionFailure(reason));
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(post("/api/switches/5/poll").principal(() -> "operator-a"))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.timestamp").exists())
            .andExpect(jsonPath("$.status").value(502))
            .andExpect(jsonPath("$.error").value("Bad Gateway"))
            .andExpect(jsonPath("$.path").value("/api/switches/5/poll"))
            .andExpect(jsonPath("$.message").value(reason));
        verify(auditService).log(eq("operator-a"), eq("SWITCH_SNMP_POLL"), eq("SWITCH"), eq(5L),
            eq(Map.of("switchId", 5L)), eq("FAILED"), contains(reason));
    }
}
