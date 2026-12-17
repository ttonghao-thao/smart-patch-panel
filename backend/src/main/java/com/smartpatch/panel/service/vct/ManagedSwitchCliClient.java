package com.smartpatch.panel.service.vct;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.apache.commons.net.telnet.TelnetClient;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
@RequiredArgsConstructor
public class ManagedSwitchCliClient implements SwitchCliClient {
    private static final Pattern USER = Pattern.compile("(?i)(?:user ?name|login)\\s*:");
    private static final Pattern PASSWORD = Pattern.compile("(?i)password\\s*:");
    private static final Pattern PROMPT = Pattern.compile("(?:<[^<>]+>|\\[[^]]+]|[\\w.()/:-]+[>#])");
    private final SshjSwitchCliClient ssh;

    @Override
    public String probeHostKey(String host, int port, int timeout) {
        return ssh.probeHostKey(host, port, timeout);
    }

    @Override
    public String execute(Target target, List<VctVendorProfile.CliCommandStep> commands) {
        if ("SSH".equals(target.protocol())) return ssh.execute(target, commands);
        if (!"TELNET".equals(target.protocol())) throw new ExecutionFailure("不支持的 CLI 协议", null);
        TelnetClient client = new TelnetClient();
        client.setReaderThread(H3cVctSession.handles(commands));
        client.setConnectTimeout(target.connectTimeoutSeconds() * 1000);
        String stage = "Telnet TCP 连接失败，请检查管理地址、监听端口与管理网访问策略";
        try {
            client.connect(target.host(), target.port());
            client.setSoTimeout(target.connectTimeoutSeconds() * 1000);
            stage = "Telnet 登录失败，请核对账号密码与设备登录提示符";
            long login = System.nanoTime() + TimeUnit.SECONDS.toNanos(target.connectTimeoutSeconds());
            receive(client.getInputStream(), USER, login);
            send(client, target.username());
            receive(client.getInputStream(), PASSWORD, login);
            send(client, target.password());
            if (H3cVctSession.handles(commands)) {
                client.setSoTimeout(target.commandTimeoutSeconds() * 1000);
                return H3cVctSession.run(target, commands, client.getInputStream(), client.getOutputStream(), "\r\n");
            }
            receive(client.getInputStream(), PROMPT, login);
            stage = "Telnet 命令未完成，请检查权限、提示符或超时设置";
            client.setSoTimeout(target.commandTimeoutSeconds() * 1000);
            StringBuilder output = new StringBuilder();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(target.commandTimeoutSeconds());
            for (var step : commands) {
                long earliest = System.nanoTime() + step.minimumWait().toNanos();
                if (earliest > deadline) throw new IOException();
                send(client, step.command());
                String reply = receive(client.getInputStream(), PROMPT, deadline);
                reply.lines().filter(line -> !line.trim().equals(step.command())).forEach(line -> output.append(line).append('\n'));
                TimeUnit.NANOSECONDS.sleep(earliest - System.nanoTime());
            }
            return output.toString().replace(target.password(), "***");
        } catch (ExecutionFailure failure) {
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ExecutionFailure("Telnet 执行已中断，请核对设备状态", interrupted);
        } catch (IOException | RuntimeException failure) {
            throw new ExecutionFailure(stage, failure);
        } finally {
            try { client.disconnect(); } catch (IOException ignored) { }
        }
    }

    private static void send(TelnetClient client, String line) throws IOException {
        if (line.chars().anyMatch(Character::isISOControl)) throw new IOException();
        var out = client.getOutputStream();
        out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static String receive(InputStream input, Pattern expected, long deadline) throws IOException {
        var bytes = new ByteArrayOutputStream();
        StringBuilder line = new StringBuilder();
        while (bytes.size() < 262144 && System.nanoTime() < deadline) {
            int ch = input.read();
            if (ch < 0) break;
            bytes.write(ch);
            if (ch == '\n' || ch == '\r') line.setLength(0);
            else if (line.length() < 512) line.append((char) ch);
            if (ch == ':' || ch == '>' || ch == ']' || ch == '#') {
                String prompt = line.toString().trim();
                if (expected.matcher(prompt).matches()) {
                    return new String(bytes.toByteArray(), 0, bytes.size() - line.length(), StandardCharsets.UTF_8);
                }
                if (USER.matcher(prompt).matches() || PASSWORD.matcher(prompt).matches()) break;
            }
        }
        throw new IOException();
    }
}
