package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestOperations;

@Slf4j
@Service
@RequiredArgsConstructor
public class CadImportWorker {

    private final CadImportService service;
    private final CadImportProperties properties;
    private final RestOperations cadConverterRestOperations;
    private final ObjectMapper objectMapper;

    @Async("cadImportExecutor")
    public void parseAsync(Long jobId, String token) {
        try {
            Path source = service.sourcePath(jobId);
            Map<String, Object> parsed = parse(source, token, service.manualRegions(jobId), service.recognitionRules(jobId));
            applyPublicUrls(parsed, service.publicOutputBase(jobId) + token + "/");
            service.saveParseResult(jobId, token, parsed);
        } catch (Exception exception) {
            log.error("CAD import parse failed, jobId={}", jobId, exception);
            service.markFailed(jobId, token, rootMessage(exception));
        }
    }

    private Map<String, Object> parse(Path source, String token, List<Map<String, Object>> regions, List<Map<String, Object>> rules) throws IOException, InterruptedException {
        if ("embedded".equalsIgnoreCase(properties.getConverterUrl())) {
            return parseEmbedded(source, token, regions, rules);
        }
        Map<String, Object> payload = Map.of(
            "sourcePath", source.toString(),
            "outputDir", source.getParent().resolve(token).toString(), "regions", regions, "recognitionRules", rules
        );
        byte[] requestBody = objectMapper.writeValueAsBytes(payload);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentLength(requestBody.length);
        ResponseEntity<Map> response = cadConverterRestOperations.postForEntity(
            properties.getConverterUrl().replaceAll("/$", "") + "/convert/building-dxf",
            new HttpEntity<>(requestBody, headers),
            Map.class
        );
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("CAD 转换服务未返回有效结果");
        }
        return objectMapper.convertValue(response.getBody(), new TypeReference<>() { });
    }

    private Map<String, Object> parseEmbedded(Path source, String token, List<Map<String, Object>> regions, List<Map<String, Object>> rules) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
            "python3",
            properties.getEmbeddedScript(),
            "--parse-file",
            source.toString(),
            "--output-dir",
            source.getParent().resolve(token).toString(), "--regions-json", objectMapper.writeValueAsString(regions),
            "--rules-json", objectMapper.writeValueAsString(rules)
        ).redirectErrorStream(true).start();
        var reader = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var result = reader.submit(() -> readLimited(process.getInputStream(), 32 * 1024 * 1024));
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                throw new IllegalStateException("CAD 解析超过 10 分钟，任务已终止。请按楼层或专业拆分 DXF 后重试。");
            }
            LimitedOutput captured;
            try { captured = result.get(5, TimeUnit.SECONDS); }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException error) {
                throw new IOException("读取解析结果失败", error);
            }
            if (captured.overflow()) throw new IOException("解析结果超过 32 MiB");
            String text = new String(captured.bytes(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0) throw new IllegalStateException(text.isBlank() ? "CAD 解析进程失败" : text);
            return objectMapper.readValue(text, new TypeReference<>() { });
        } finally {
            process.destroyForcibly();
            reader.shutdownNow();
        }
    }

    private LimitedOutput readLimited(java.io.InputStream input, int limit) throws IOException {
        var output = new java.io.ByteArrayOutputStream(Math.min(limit, 64 * 1024));
        byte[] buffer = new byte[8192];
        int read;
        boolean overflow = false;
        while ((read = input.read(buffer)) != -1) {
            int remaining = limit - output.size();
            if (remaining > 0) output.write(buffer, 0, Math.min(read, remaining));
            if (read > remaining) overflow = true;
        }
        return new LimitedOutput(output.toByteArray(), overflow);
    }

    private record LimitedOutput(byte[] bytes, boolean overflow) { }

    @SuppressWarnings("unchecked")
    private void applyPublicUrls(Map<String, Object> parsed, String baseUrl) {
        Object sheetsValue = parsed.get("sheets");
        if (!(sheetsValue instanceof List<?> sheets)) {
            return;
        }
        for (Object value : sheets) {
            if (!(value instanceof Map<?, ?> raw)) {
                continue;
            }
            Map<String, Object> sheet = (Map<String, Object>) raw;
            Object fileName = sheet.remove("previewFileName");
            if (fileName != null && !String.valueOf(fileName).isBlank()) {
                sheet.put("previewUrl", baseUrl + fileName);
            }
        }
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException) {
                return "连接 CAD 转换服务或等待响应超时，请稍后重试";
            }
            if (current instanceof HttpStatusCodeException statusError) {
                String converterMessage = converterMessage(statusError.getResponseBodyAsString());
                if (converterMessage != null) {
                    if (statusError.getStatusCode().isSameCodeAs(HttpStatus.GATEWAY_TIMEOUT)) {
                        return converterMessage;
                    }
                    return "CAD 转换服务拒绝请求：" + converterMessage;
                }
            }
            if (current.getCause() == null) {
                break;
            }
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }

    private String converterMessage(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            String message = objectMapper.readTree(responseBody).path("message").asText();
            return message.isBlank() ? null : message;
        } catch (Exception ignored) {
            return null;
        }
    }
}
