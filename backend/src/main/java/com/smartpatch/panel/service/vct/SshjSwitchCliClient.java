package com.smartpatch.panel.service.vct;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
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
import net.schmizz.sshj.common.DisconnectReason;
import net.schmizz.sshj.common.SSHException;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.transport.verification.FingerprintVerifier;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import org.springframework.stereotype.Component;

@Component
public class SshjSwitchCliClient implements SwitchCliClient {

    private static final long QUIET_MILLIS = 250;

    @Override
    public String execute(Target target, List<VctVendorProfile.CliCommandStep> commands) {
        String failureMessage = "SSH 客户端初始化失败，请检查服务端 SSH 运行环境和指纹配置";
        try (SSHClient ssh = new SSHClient()) {
            configureTimeouts(ssh, target.connectTimeoutSeconds(), target.commandTimeoutSeconds());
            ssh.addHostKeyVerifier(FingerprintVerifier.getInstance(target.hostKeyFingerprint()));
            failureMessage = "SSH 连接或握手失败，请检查后端到交换机管理地址和 SSH 端口的连通性";
            ssh.connect(target.host(), target.port());
            failureMessage = "SSH 登录认证失败，请检查已保存的凭据和交换机 SSH 登录权限";
            char[] password = target.password().toCharArray();
            try {
                ssh.authPassword(target.username(), password);
            } finally {
                java.util.Arrays.fill(password, '\0');
            }
            failureMessage = "SSH 已登录，但无法打开交互式 CLI，请检查账号的 CLI 权限";
            try (Session session = ssh.startSession()) {
                session.allocateDefaultPTY();
                try (Session.Shell shell = session.startShell()) {
                    failureMessage = "SSH 已打开 CLI，但命令会话失败，请检查命令权限、会话和超时配置";
                    if (H3cVctSession.handles(commands)) {
                        return H3cVctSession.run(target, commands, shell.getInputStream(), shell.getOutputStream(), "\n");
                    }
                    return executeCommands(shell, commands, Duration.ofSeconds(target.commandTimeoutSeconds()));
                }
            }
        } catch (ExecutionFailure failure) {
            throw failure;
        } catch (IOException | RuntimeException error) {
            throw new ExecutionFailure(connectionMessage(error, failureMessage), error);
        }
    }

    @Override
    public String probeHostKey(String host, int port, int connectTimeoutSeconds) {
        AtomicReference<String> fingerprint = new AtomicReference<>();
        String failureMessage = "SSH 主机指纹探测失败，请检查交换机管理地址、SSH 端口与握手配置";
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
                failureMessage = "交换机未返回可核对的 SSH 主机公钥，请检查 SSH 服务配置";
                throw new IllegalStateException(failureMessage);
            }
            return fingerprint.get();
        } catch (IOException | RuntimeException error) {
            throw new ExecutionFailure(connectionMessage(error, failureMessage), error);
        }
    }

    private String connectionMessage(Throwable error, String fallback) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException && "Connection refused".equalsIgnoreCase(cause.getMessage())) {
                return "SSH TCP 连接被拒绝，请核对交换机管理地址、服务监听端口与管理网访问策略";
            }
            if (cause instanceof SocketTimeoutException) {
                return "SSH 通信超时。" + fallback;
            }
            if (cause instanceof NoRouteToHostException) {
                return "后端无法路由到交换机管理地址，请检查管理网路由与访问策略";
            }
            if (cause instanceof UnknownHostException) {
                return "SSH 管理地址无法解析，请核对交换机管理地址";
            }
            if (cause instanceof SSHException sshError) {
                if (sshError.getDisconnectReason() == DisconnectReason.HOST_KEY_NOT_VERIFIABLE) {
                    return "SSH 主机指纹校验失败，请通过交换机控制台或现场资料重新核对指纹";
                }
                if (sshError.getDisconnectReason() == DisconnectReason.KEY_EXCHANGE_FAILED) {
                    return "SSH 密钥交换失败，请核对交换机固件和 SSH 算法配置";
                }
            }
        }
        return fallback;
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
                throw new SocketTimeoutException("VCT CLI 命令执行超时");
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
        throw new SocketTimeoutException("VCT CLI 命令执行超时");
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
}
