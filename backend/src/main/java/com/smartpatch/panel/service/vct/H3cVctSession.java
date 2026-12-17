package com.smartpatch.panel.service.vct;

import com.smartpatch.panel.service.vct.SwitchCliClient.ExecutionFailure;
import com.smartpatch.panel.service.vct.SwitchCliClient.Target;
import com.smartpatch.panel.service.vct.VctVendorProfile.CliCommandStep;
import com.smartpatch.panel.service.vct.VctVendorProfile.View;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Both transports close their dedicated shell after the interface command returns. */
final class H3cVctSession {
    private static final Pattern PROMPT = Pattern.compile("<[^<>\\r\\n]+>|\\[[^\\]\\r\\n]+]");
    private static final Pattern CONFIRM = Pattern.compile("(?i).*(?:\\[|\\()\\s*[yn]\\s*/\\s*[yn]\\s*(?:\\]|\\))");

    private H3cVctSession() {}

    static boolean handles(List<CliCommandStep> commands) {
        return !commands.isEmpty() && commands.get(0).expectedView() != null;
    }

    static String run(Target target, List<CliCommandStep> commands, InputStream in, OutputStream out, String newline) {
        long started = System.nanoTime();
        long deadline = started + TimeUnit.SECONDS.toNanos(target.commandTimeoutSeconds());
        String stage = "登录后等待用户视图";
        StringBuilder transcript = new StringBuilder();
        try {
            String prompt = read(in, deadline, stage).prompt();
            if (!prompt.startsWith("<")) throw new IOException("unexpected login view");
            String host = prompt.substring(1, prompt.length() - 1);
            String iface = null;
            View view = View.USER;
            for (int i = 0; i < commands.size(); i++) {
                var step = commands.get(i);
                String command = step.command();
                stage = "第 " + (i + 1) + " 步 " + view + " 视图 " + command;
                if (System.nanoTime() >= deadline) throw new SocketTimeoutException();
                out.write((command + newline).getBytes(StandardCharsets.UTF_8));
                out.flush();
                Reply reply = read(in, deadline, stage);
                transcript.append(prompt).append(reply.body()).append('\n');
                String error = VctResultParser.commandError(reply.body());
                if (error != null) {
                    throw new ExecutionFailure(stage + " 被拒绝（" + error + "），请核对命令视图和权限",
                        null, transcript.toString());
                }
                if (command.startsWith("interface ")) iface = command.substring("interface ".length());
                prompt = reply.prompt();
                boolean matches = switch (step.expectedView()) {
                    case USER -> prompt.equals("<" + host + ">");
                    case SYSTEM -> prompt.equals("[" + host + "]");
                    case INTERFACE -> prompt.startsWith("[" + host + "-")
                        && canonical(prompt.substring(host.length() + 2, prompt.length() - 1)).equals(canonical(iface));
                };
                if (!matches) {
                    throw new ExecutionFailure(stage + " 未返回预期的目标视图，已停止，请核对接口与权限", null, transcript.toString());
                }
                view = step.expectedView();
            }
            return transcript.append(prompt).toString();
        } catch (ExecutionFailure failure) {
            throw new ExecutionFailure(failure.getMessage() + elapsed(started), failure, failure.output());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ExecutionFailure(stage + " 执行中断，请核对设备状态" + elapsed(started), interrupted);
        } catch (IOException error) {
            String reason = error instanceof SocketTimeoutException ? " 等待提示符超时" : " 未取得完整提示符";
            throw new ExecutionFailure(stage + reason + "，请核对设备状态和登录权限" + elapsed(started), error);
        }
    }

    private static String elapsed(long started) {
        return "（会话耗时 " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) + " ms）";
    }

    private static String canonical(String name) {
        return name.toLowerCase(Locale.ROOT).replaceFirst("^(g|ge|gi)(?=[0-9])", "gigabitethernet")
            .replaceFirst("^(e|eth)(?=[0-9])", "ethernet");
    }

    private record Reply(String body, String prompt) {}

    private static Reply read(InputStream input, long deadline, String stage) throws IOException, InterruptedException {
        byte[] data = new byte[262144];
        int size = 0;
        int lineStart = 0;
        while (System.nanoTime() < deadline) {
            if (input.available() == 0) {
                Thread.sleep(15);
                continue;
            }
            int ch = input.read();
            if (ch < 0 || size >= data.length) throw new IOException();
            data[size++] = (byte) ch;
            if (ch == '\r' || ch == '\n') lineStart = size;
            if (ch != '>' && ch != ']' && ch != ')') continue;
            if (size - lineStart > 512) continue;
            String line = new String(data, lineStart, size - lineStart, StandardCharsets.UTF_8).trim();
            if (CONFIRM.matcher(line).matches()) {
                throw new ExecutionFailure(stage + " 请求额外交互确认，已停止，未自动应答，请核对设备提示", null);
            }
            if (PROMPT.matcher(line).matches()) {
                return new Reply(new String(data, 0, lineStart, StandardCharsets.UTF_8), line);
            }
        }
        throw new SocketTimeoutException();
    }
}
