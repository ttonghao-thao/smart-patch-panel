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
import com.smartpatch.panel.service.SnmpMacScanService;
import com.smartpatch.panel.service.SnmpMacScanWorker;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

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
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new SwitchOperationErrorAdvice()).build();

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

    @Test
    void returnsTheScanValidationReasonWithoutChangingTheStatus() throws Exception {
        var scans = mock(SnmpMacScanService.class);
        String reason = "起始 IP 不能大于结束 IP";
        when(scans.preview("192.0.2.2", "192.0.2.1", null))
            .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, reason));
        var mvc = MockMvcBuilders.standaloneSetup(new ScanController(scans, mock(SnmpMacScanWorker.class)))
            .setControllerAdvice(new SwitchOperationErrorAdvice()).build();

        mvc.perform(post("/api/scan-jobs/preview").principal(() -> "operator-a")
                .contentType(MediaType.APPLICATION_JSON).content("{\"startIp\":\"192.0.2.2\",\"endIp\":\"192.0.2.1\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(reason));
    }

    @Test
    void keepsRawDatabaseMessagesOutOfTheResponseAndAudit() throws Exception {
        when(pollingService.pollSwitch(5L)).thenThrow(new DataIntegrityViolationException("raw SQL error"));
        var mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new BasicDataConstraintAdvice(), new SwitchOperationErrorAdvice()).build();
        mvc.perform(post("/api/switches/5/poll").principal(() -> "operator-a"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.message").value("运维数据读取或保存失败，请管理员检查后台服务日志"));
        verify(auditService).log("operator-a", "SWITCH_SNMP_POLL", "SWITCH", 5L, Map.of("switchId", 5L), "FAILED",
            "交换机 SNMP 采集处理失败，请检查后台服务日志");
    }
}
