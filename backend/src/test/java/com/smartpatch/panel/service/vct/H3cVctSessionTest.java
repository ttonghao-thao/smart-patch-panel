package com.smartpatch.panel.service.vct;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.connection.channel.direct.Session;
import org.junit.jupiter.api.Test;

class H3cVctSessionTest {
    private static final String PORT = "GigabitEthernet1/0/23";
    private static final String SYSTEM = "<hx>screen-length disable\r\n<hx>system-view\r\n[hx]";
    private static final String INTERFACE = SYSTEM + "interface " + PORT + "\r\n[hx-" + PORT + "]";
    private final SwitchCliClient.Target target = new SwitchCliClient.Target("192.0.2.1", 22, "ops", "lab-only",
        "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", 3, 3);
    private final ByteArrayOutputStream sent = new ByteArrayOutputStream();

    @Test
    void sshUsesInterfaceViewAndParsesFourOpenPairsFromTheSameCommand() throws Exception {
        String data = INTERFACE + """
            virtual-cable-test
            Cable status:
            Pair A length: 6 meters
            Pair B length: 7 meters
            Pair C length: 11 meters
            Pair D length: 7 meters
            Pair A state: Abnormal(open)
            Pair B state: Abnormal(open)
            Pair C state: Abnormal(open)
            Pair D state: Abnormal(open)
            Pair Impedance mismatch: no
            [hx-GigabitEthernet1/0/23]""";
        var session = mock(Session.class);
        var shell = mock(Session.Shell.class);
        when(session.startShell()).thenReturn(shell);
        when(shell.getInputStream()).thenReturn(stream(data));
        when(shell.getOutputStream()).thenReturn(sent);
        try (var ignored = mockConstruction(SSHClient.class, (ssh, context) -> when(ssh.startSession()).thenReturn(session))) {
            var output = new ManagedSwitchCliClient(new SshjSwitchCliClient()).execute(target,
                VctVendorProfile.H3C_COMWARE.vctCommands(PORT));
            assertThat(sent.toString()).isEqualTo("screen-length disable\nsystem-view\ninterface " + PORT + "\nvirtual-cable-test\n");
            var result = new VctResultParser().parse(output);
            assertThat(result.resultStatus()).isEqualTo("FAULT");
            assertThat(result.faultDistanceMeters()).isEqualByComparingTo("6");
            assertThat(result.pairs().values()).extracting(VctParsedResult.PairResult::state).containsOnly("OPEN");
            assertThat(result.pairs().values()).extracting(p -> p.lengthMeters().intValueExact()).containsExactly(6,7,11,7);
        }
    }

    @Test
    void telnetWaitsForCompleteOverallResponseAndExcludesLogin() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var session = CompletableFuture.runAsync(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(4000);
                    var input = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    var output = new PrintWriter(socket.getOutputStream(), true);
                    for (var prompt : new String[]{"Username:", "Password:", "lab-only\r\n<H3C>", "screen-length disable\r\n<H3C>",
                        "system-view\r\n[H3C]", "interface Ethernet1/0/3\r\n[H3C-Ethernet1/0/3]"}) {
                        output.print(prompt);
                        output.flush();
                        assertThat(input.readLine()).isNotNull();
                    }
                    output.print("virtual-cable-test\r\nCable status: normal, ");
                    output.flush();
                    Thread.sleep(320);
                    output.print("1 metre(s)\r\nPair Impedance mismatch: no\r\nNear-end crosstalk: - db\r\n[H3C-Ethernet1/0/3]");
                    output.flush();
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            var telnet = new SwitchCliClient.Target(server.getInetAddress().getHostAddress(), server.getLocalPort(),
                "ops", "lab-only", null, 3, 4, "TELNET");
            String output = new ManagedSwitchCliClient(null).execute(telnet, VctVendorProfile.H3C_COMWARE.vctCommands("Ethernet1/0/3"));
            session.get(6, TimeUnit.SECONDS);
            assertThat(output).doesNotContain("lab-only");
            var result = new VctResultParser().parse(output);
            assertThat(result.resultStatus()).isEqualTo("NORMAL");
            assertThat(result.cableLengthMeters()).isEqualByComparingTo("1");
            assertThat(result.pairs()).containsOnlyKeys("overall");
        }
    }

    @Test
    void stopsOnCommandErrorWithoutCopyingRawTextToMessage() {
        assertThatThrownBy(() -> run(SYSTEM + "interface " + PORT + "\r\n % Unrecognized command found at '^' position. private-text\r\n[hx]"))
            .isInstanceOf(SwitchCliClient.ExecutionFailure.class).hasMessageContaining("interface " + PORT)
            .hasMessageContaining("Unrecognized command").hasMessageNotContaining("private-text");
        assertThat(sent.toString()).doesNotContain("virtual-cable-test");
    }

    @Test
    void wrongInterfaceNeverStartsTest() {
        assertThatThrownBy(() -> run(SYSTEM + "interface " + PORT + "\r\n[hx-GigabitEthernet1/0/2]"))
            .hasMessageContaining("目标视图");
        assertThat(sent.toString()).doesNotContain("virtual-cable-test");
    }

    @Test
    void neverConfirmsOrRetriesUnexpectedInteraction() {
        assertThatThrownBy(() -> run(INTERFACE + "virtual-cable-test\r\nContinue? [Y/N]:"))
            .hasMessageContaining("未自动应答");
        assertThat(sent.toString()).endsWith("virtual-cable-test\n").containsOnlyOnce("virtual-cable-test");
    }

    @Test
    void incompleteOutputDoesNotCountAsSuccessOrTriggerRetry() {
        var shortTimeout = new SwitchCliClient.Target("192.0.2.1", 22, "ops", "lab-only",
            target.hostKeyFingerprint(), 3, 1);
        assertThatThrownBy(() -> H3cVctSession.run(shortTimeout, VctVendorProfile.H3C_COMWARE.vctCommands(PORT),
            stream(INTERFACE + "virtual-cable-test\r\nCable status: normal, 1 metre(s)\r\n"), sent, "\n"))
            .hasMessageContaining("virtual-cable-test").hasMessageContaining("提示符超时");
        assertThat(sent.toString()).containsOnlyOnce("virtual-cable-test");
    }

    private void run(String reply) {
        H3cVctSession.run(target, VctVendorProfile.H3C_COMWARE.vctCommands(PORT), stream(reply), sent, "\n");
    }

    private InputStream stream(String reply) {
        return new ByteArrayInputStream(reply.getBytes(StandardCharsets.UTF_8));
    }
}
