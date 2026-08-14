package com.smartpatch.panel.service.vct;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.transport.verification.FingerprintVerifier;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import org.springframework.stereotype.Component;

@Component
public class SshjSwitchCliClient implements SwitchCliClient {

    private static final long QUIET_MILLIS = 250;

    @Override
    public String execute(Target target, List<VctVendorProfile.CliCommandStep> commands) {
        try (SSHClient ssh = new SSHClient()) {
            configureTimeouts(ssh, target.connectTimeoutSeconds(), target.commandTimeoutSeconds());
            ssh.addHostKeyVerifier(FingerprintVerifier.getInstance(target.hostKeyFingerprint()));
            ssh.connect(target.host(), target.port());
            char[] password = target.password().toCharArray();
            try {
                ssh.authPassword(target.username(), password);
            } finally {
                java.util.Arrays.fill(password, '\0');
            }
            try (Session session = ssh.startSession()) {
                session.allocateDefaultPTY();
                try (Session.Shell shell = session.startShell()) {
                    return executeCommands(shell, commands, Duration.ofSeconds(target.commandTimeoutSeconds()));
                }
            }
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException(safeMessage(error), error);
        }
    }

    @Override
    public String probeHostKey(String host, int port, int connectTimeoutSeconds) {
        AtomicReference<String> fingerprint = new AtomicReference<>();
        try (SSHClient ssh = new SSHClient()) {
            ssh.setConnectTimeout(Math.multiplyExact(connectTimeoutSeconds, 1_000));
            ssh.setTimeout(Math.multiplyExact(connectTimeoutSeconds, 1_000));
            ssh.addHostKeyVerifier(new HostKeyVerifier() {
                @Override
                public boolean verify(String hostname, int sshPort, PublicKey publicKey) {
                    fingerprint.set(fingerprint(publicKey));
                    return true;
                }

                @Override
                public List<String> findExistingAlgorithms(String hostname, int sshPort) {
                    return List.of();
                }
            });
            ssh.connect(host, port);
            if (fingerprint.get() == null) {
                throw new IllegalStateException("交换机未返回 SSH 主机密钥");
            }
            return fingerprint.get();
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException(safeMessage(error), error);
        }
    }

    private String executeCommands(
        Session.Shell shell,
        List<VctVendorProfile.CliCommandStep> commands,
        Duration totalTimeout
    ) throws IOException {
        long deadline = System.nanoTime() + totalTimeout.toNanos();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        InputStream input = shell.getInputStream();
        InputStream error = shell.getErrorStream();
        OutputStream commandStream = shell.getOutputStream();
        readUntilQuiet(input, error, output, Duration.ofMillis(300), deadline);
        for (VctVendorProfile.CliCommandStep step : commands) {
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("VCT CLI 命令执行超时");
            }
            commandStream.write((step.command() + "\n").getBytes(StandardCharsets.UTF_8));
            commandStream.flush();
            readUntilQuiet(input, error, output, step.minimumWait(), deadline);
        }
        commandStream.write("exit\n".getBytes(StandardCharsets.UTF_8));
        commandStream.flush();
        readUntilQuiet(input, error, output, Duration.ofMillis(300), deadline);
        shell.join(1, TimeUnit.SECONDS);
        return output.toString(StandardCharsets.UTF_8);
    }

    private void readUntilQuiet(
        InputStream input,
        InputStream error,
        ByteArrayOutputStream output,
        Duration minimumWait,
        long deadline
    ) throws IOException {
        long minimumEnd = System.nanoTime() + minimumWait.toNanos();
        long lastDataAt = System.nanoTime();
        byte[] buffer = new byte[4096];
        while (System.nanoTime() < deadline) {
            boolean read = drain(input, output, buffer) | drain(error, output, buffer);
            if (read) {
                lastDataAt = System.nanoTime();
            }
            boolean minimumElapsed = System.nanoTime() >= minimumEnd;
            boolean quiet = System.nanoTime() - lastDataAt >= TimeUnit.MILLISECONDS.toNanos(QUIET_MILLIS);
            if (minimumElapsed && quiet) {
                return;
            }
            try {
                Thread.sleep(40);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("VCT CLI 执行被中断", interrupted);
            }
        }
        throw new IllegalStateException("VCT CLI 命令执行超时");
    }

    private boolean drain(InputStream stream, ByteArrayOutputStream output, byte[] buffer) throws IOException {
        boolean read = false;
        while (stream.available() > 0) {
            int length = stream.read(buffer, 0, Math.min(buffer.length, stream.available()));
            if (length <= 0) {
                break;
            }
            output.write(buffer, 0, length);
            read = true;
        }
        return read;
    }

    private void configureTimeouts(SSHClient ssh, int connectSeconds, int commandSeconds) {
        ssh.setConnectTimeout(Math.multiplyExact(connectSeconds, 1_000));
        ssh.setTimeout(Math.multiplyExact(commandSeconds, 1_000));
    }

    private String fingerprint(PublicKey publicKey) {
        try {
            byte[] sshKeyBlob = new Buffer.PlainBuffer().putPublicKey(publicKey).getCompactData();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sshKeyBlob);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("JVM 不支持 SHA-256 主机指纹", error);
        }
    }

    private String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
