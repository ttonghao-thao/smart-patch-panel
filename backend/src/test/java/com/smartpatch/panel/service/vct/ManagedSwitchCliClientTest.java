package com.smartpatch.panel.service.vct;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.net.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ManagedSwitchCliClientTest {
    @Test
    void telnetWaitsForLoginAndPromptAndExcludesLoginTranscript() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var session = CompletableFuture.runAsync(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(3000);
                    var input = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    var output = new PrintWriter(socket.getOutputStream(), true);
                    output.print("Username: "); output.flush();
                    assertEquals("ops", input.readLine());
                    output.print("Password: "); output.flush();
                    assertEquals("secret", input.readLine());
                    output.print("secret\r\n<switch>"); output.flush();
                    assertEquals("display version", input.readLine());
                    output.print("display version\r\nVersion 1\r\n<switch>"); output.flush();
                } catch (IOException e) { throw new UncheckedIOException(e); }
            });
            var target = new SwitchCliClient.Target(server.getInetAddress().getHostAddress(), server.getLocalPort(),
                "ops", "secret", null, 3, 10, "TELNET");
            var output = new ManagedSwitchCliClient(null).execute(target,
                List.of(new VctVendorProfile.CliCommandStep("display version", Duration.ZERO)));
            session.get(5, TimeUnit.SECONDS);
            assertEquals("Version 1", output.trim());
        }
    }

    @Test
    void unknownProtocolNeverFallsBack() {
        var target = new SwitchCliClient.Target("localhost", 23, "ops", "secret", null, 3, 10, "OTHER");
        assertThrows(SwitchCliClient.ExecutionFailure.class,
            () -> new ManagedSwitchCliClient(null).execute(target, List.of()));
    }
}
