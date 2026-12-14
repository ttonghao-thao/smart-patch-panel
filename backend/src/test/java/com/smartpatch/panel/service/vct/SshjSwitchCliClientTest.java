package com.smartpatch.panel.service.vct;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.common.DisconnectReason;
import net.schmizz.sshj.transport.TransportException;
import org.junit.jupiter.api.Test;

class SshjSwitchCliClientTest {

    @Test
    void reportsRejectedHostKeyWithSafeDiagnostic() throws Exception {
        var target = new SwitchCliClient.Target("192.0.2.10", 22, "vct-user", "test-password",
            "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", 10, 45);
        try (var clients = mockConstruction(SSHClient.class, (ssh, context) ->
            doThrow(new TransportException(DisconnectReason.HOST_KEY_NOT_VERIFIABLE, "raw host key detail"))
                .when(ssh).connect(target.host(), target.port()))) {
            assertThatThrownBy(() -> new SshjSwitchCliClient().execute(target, VctVendorProfile.H3C_COMWARE.connectionTestCommands()))
                .isInstanceOf(SwitchCliClient.ExecutionFailure.class)
                .hasMessageContaining("SSH 主机指纹校验失败")
                .hasMessageNotContaining("raw host key detail");
            verify(clients.constructed().get(0), never()).authPassword(eq(target.username()), any(char[].class));
        }
    }
}
