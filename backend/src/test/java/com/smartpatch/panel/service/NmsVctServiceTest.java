package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartpatch.panel.controller.NmsVctController;
import com.smartpatch.panel.controller.SwitchOperationErrorAdvice;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.vct.SshjSwitchCliClient;
import com.smartpatch.panel.service.vct.SwitchCliClient;
import com.smartpatch.panel.service.vct.VctCredentialCipher;
import com.smartpatch.panel.service.vct.VctJobRequested;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class NmsVctServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final VctCredentialCipher credentialCipher = org.mockito.Mockito.mock(VctCredentialCipher.class);
    private final SwitchCliClient cliClient = org.mockito.Mockito.mock(SwitchCliClient.class);
    private final ApplicationEventPublisher publisher = org.mockito.Mockito.mock(ApplicationEventPublisher.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final NmsVctService service = new NmsVctService(jdbcTemplate, credentialCipher, cliClient, publisher, auditService);

    @Test
    void createsPendingSshCliJobAndDispatchesAfterRequest() {
        when(jdbcTemplate.queryForMap(startsWith("select sp.*"), eq(31L))).thenReturn(port("RJ45"));
        when(credentialCipher.isConfigured()).thenReturn(true);
        when(jdbcTemplate.queryForMap(startsWith("select cfg.*"), eq(5L))).thenReturn(enabledConfig());
        when(jdbcTemplate.queryForObject(
            startsWith("insert into nms_vct_jobs"), eq(Long.class), anyString(), eq(5L), eq(31L),
            eq("MANUAL"), isNull(), eq("operator"), eq("SSH_CLI"), eq("CISCO_IOS"), eq(101L), eq("Gi1/0/1"), eq("192.0.2.10"),
            eq("SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"), eq(22)
        )).thenReturn(77L);
        when(jdbcTemplate.queryForMap(startsWith("select j.status"), eq(77L))).thenReturn(Map.of(
            "id", 77L, "job_no", "VCT-1-31", "status", "PENDING"
        ));

        Map<String, Object> result = service.requestManualTest(31L, "MANUAL", "operator", true);

        assertThat(result).containsEntry("status", "PENDING");
        verify(publisher).publishEvent(eq(new VctJobRequested(77L)));
        verify(cliClient, never()).execute(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void rejectsKnownFiberPortWithoutCreatingJob() {
        when(jdbcTemplate.queryForMap(startsWith("select sp.*"), eq(31L))).thenReturn(port("SFP_FIBER"));
        when(credentialCipher.isConfigured()).thenReturn(true);
        when(jdbcTemplate.queryForMap(startsWith("select cfg.*"), eq(5L))).thenReturn(enabledConfig());

        assertThatThrownBy(() -> service.requestManualTest(31L, "MANUAL", "operator", true))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("已唯一绑定并确认的交换机电口");
        verify(publisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void requiresExplicitServiceImpactConfirmationBeforeDatabaseLookup() {
        assertThatThrownBy(() -> service.requestManualTest(31L, "MANUAL", "operator", false))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("可能短暂中断");
        verify(jdbcTemplate, never()).queryForMap(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void resolvesAConfiguredDevicePortToItsUniqueReadyObservedInterface() {
        when(jdbcTemplate.queryForList(startsWith("select sp.id"), eq(Long.class), eq(101L)))
            .thenReturn(List.of(31L));
        when(jdbcTemplate.queryForMap(startsWith("select sp.*"), eq(31L))).thenReturn(port("RJ45"));
        when(credentialCipher.isConfigured()).thenReturn(true);
        when(jdbcTemplate.queryForMap(startsWith("select cfg.*"), eq(5L))).thenReturn(enabledConfig());
        when(jdbcTemplate.queryForObject(
            startsWith("insert into nms_vct_jobs"), eq(Long.class), anyString(), eq(5L), eq(31L),
            eq("MANUAL"), isNull(), eq("operator"), eq("SSH_CLI"), eq("CISCO_IOS"), eq(101L), eq("Gi1/0/1"), eq("192.0.2.10"),
            eq("SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"), eq(22)
        )).thenReturn(78L);
        when(jdbcTemplate.queryForMap(startsWith("select j.status"), eq(78L))).thenReturn(Map.of(
            "id", 78L, "job_no", "VCT-1-31", "status", "PENDING"
        ));

        Map<String, Object> result = service.requestManualTestForDevicePort(101L, "MANUAL", "operator", true);

        assertThat(result).containsEntry("status", "PENDING");
        verify(publisher).publishEvent(eq(new VctJobRequested(78L)));
    }

    @Test
    void rejectsUncollectedConfiguredDevicePortWithoutCreatingAJob() {
        when(jdbcTemplate.queryForList(startsWith("select sp.id"), eq(Long.class), eq(101L)))
            .thenReturn(List.of());

        assertThatThrownBy(() -> service.requestManualTestForDevicePort(101L, "MANUAL", "operator", true))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("尚未采集、未唯一绑定");
        verify(publisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void reportsSafeConnectionFailureOverHttpAndPersistsItForReadiness() throws Exception {
        prepareConnectionTest();
        String message = "SSH 登录认证失败，请检查已保存的凭据和交换机 SSH 登录权限";
        when(credentialCipher.decrypt("v1:cipher")).thenReturn("test-password");
        when(cliClient.execute(any(), anyList())).thenThrow(new SwitchCliClient.ExecutionFailure(
            message, new IllegalStateException("raw upstream detail")));
        when(jdbcTemplate.queryForMap(eq("select * from nms_switches where id = ?"), eq(5L)))
            .thenReturn(Map.of("id", 5L));
        when(jdbcTemplate.queryForMap(startsWith("select sw.online_status"), eq(5L))).thenReturn(new LinkedHashMap<>(
            Map.of("last_test_status", "FAILED", "last_test_message", message)));

        var mvc = MockMvcBuilders.standaloneSetup(new NmsVctController(service))
            .setControllerAdvice(new SwitchOperationErrorAdvice()).build();
        mvc.perform(post("/api/nms-vct/switches/5/test-connection").principal(() -> "admin"))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.message").value(message))
            .andExpect(jsonPath("$.trace").doesNotExist());
        verify(jdbcTemplate).update(startsWith("update nms_switch_cli_configs"), eq("FAILED"), eq(message), eq(5L));
        verify(auditService).log("admin", "VCT_CLI_CONNECTION_TEST", "SWITCH", 5L,
            Map.of("vendorProfile", "CISCO_IOS"), "FAILED", message);
        mvc.perform(get("/api/nms-vct/switches/5/readiness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.last_test_status").value("FAILED"))
            .andExpect(jsonPath("$.last_test_message").value(message));
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void identifiesCredentialFailureBeforeAttemptingSsh() {
        prepareConnectionTest();
        when(credentialCipher.decrypt("v1:cipher")).thenThrow(new IllegalStateException("raw credential detail"));

        assertThatThrownBy(() -> service.testCliConfig(5L, "admin"))
            .isInstanceOf(NmsVctService.SshOperationFailure.class)
            .hasMessageContaining("SSH 凭据读取失败")
            .hasMessageNotContaining("raw credential detail");
        verify(cliClient, never()).execute(any(), anyList());
    }

    @Test
    void identifiesMissingCliOutput() {
        prepareConnectionTest();
        when(credentialCipher.decrypt("v1:cipher")).thenReturn("test-password");
        when(cliClient.execute(any(), anyList())).thenReturn(" ");

        assertThatThrownBy(() -> service.testCliConfig(5L, "admin"))
            .isInstanceOf(NmsVctService.SshOperationFailure.class)
            .hasMessageContaining("交换机未返回 CLI 输出");
    }

    @Test
    void rejectsAnExplicitCliCommandErrorAfterLogin() {
        prepareConnectionTest();
        when(credentialCipher.decrypt("v1:cipher")).thenReturn("test-password");
        when(cliClient.execute(any(), anyList())).thenReturn("<Switch> display version\nPermission denied");

        assertThatThrownBy(() -> service.testCliConfig(5L, "admin"))
            .isInstanceOf(NmsVctService.SshOperationFailure.class)
            .hasMessageContaining("交换机拒绝或无法识别只读 CLI 命令");
    }

    @Test
    void reportsRefusedFingerprintProbeWithoutUpdatingSavedCliConfiguration() throws Exception {
        when(jdbcTemplate.queryForMap(eq("select * from nms_switches where id = ?"), eq(13L)))
            .thenReturn(Map.of("id", 13L, "mgmt_ip", "127.0.0.1"));
        var probeService = new NmsVctService(jdbcTemplate, credentialCipher, new SshjSwitchCliClient(), publisher, auditService);
        var mvc = MockMvcBuilders.standaloneSetup(new NmsVctController(probeService))
            .setControllerAdvice(new SwitchOperationErrorAdvice()).build();
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        mvc.perform(post("/api/nms-vct/switches/13/probe-host-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sshPort\":%d,\"connectTimeoutSeconds\":3}".formatted(port)))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.message").value("SSH TCP 连接被拒绝，请核对交换机管理地址、服务监听端口与管理网访问策略"))
            .andExpect(jsonPath("$.hostKeyFingerprint").doesNotExist());
        verify(jdbcTemplate).queryForMap("select * from nms_switches where id = ?", 13L);
        verifyNoMoreInteractions(jdbcTemplate);
        verifyNoInteractions(credentialCipher, publisher, auditService);
    }

    private void prepareConnectionTest() {
        when(credentialCipher.isConfigured()).thenReturn(true);
        when(jdbcTemplate.queryForMap(startsWith("select cfg.*"), eq(5L))).thenReturn(enabledConfig());
    }

    private Map<String, Object> port(String portType) {
        boolean copper = "RJ45".equals(portType);
        return Map.of(
            "id", 31L,
            "switch_id", 5L,
            "device_port_id", 101L,
            "mgmt_ip", "192.0.2.10",
            "if_name", "Gi1/0/1",
            "port_type", portType,
            "medium_type", copper ? "COPPER" : "FIBER",
            "physical_interface", true,
            "vendor_profile", "CISCO_IOS"
        );
    }

    private Map<String, Object> enabledConfig() {
        return Map.of(
            "switch_id", 5L,
            "vendor_profile", "CISCO_IOS",
            "mgmt_ip", "192.0.2.10",
            "ssh_port", 22,
            "username", "vct-user",
            "encrypted_password", "v1:cipher",
            "host_key_fingerprint", "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "connect_timeout_seconds", 10,
            "command_timeout_seconds", 45
        );
    }
}
