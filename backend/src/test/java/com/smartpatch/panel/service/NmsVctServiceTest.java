package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.vct.SwitchCliClient;
import com.smartpatch.panel.service.vct.VctCredentialCipher;
import com.smartpatch.panel.service.vct.VctJobRequested;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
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
            eq("MANUAL"), isNull(), eq("operator"), eq("CISCO_IOS"), eq(101L), eq("Gi1/0/1"), eq("192.0.2.10"),
            eq("SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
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
            eq("MANUAL"), isNull(), eq("operator"), eq("CISCO_IOS"), eq(101L), eq("Gi1/0/1"), eq("192.0.2.10"),
            eq("SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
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
