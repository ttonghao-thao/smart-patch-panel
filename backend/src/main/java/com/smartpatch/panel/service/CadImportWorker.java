package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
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
    public void parseAsync(Long jobId) {
        try {
            service.markParsing(jobId);
            Path source = service.sourcePath(jobId);
            Map<String, Object> parsed = parse(source);
            applyPublicUrls(parsed, service.publicOutputBase(jobId));
            service.saveParseResult(jobId, parsed);
        } catch (Exception exception) {
            log.error("CAD import parse failed, jobId={}", jobId, exception);
            service.markFailed(jobId, rootMessage(exception));
        }
    }

    private Map<String, Object> parse(Path source) throws IOException, InterruptedException {
        if ("embedded".equalsIgnoreCase(properties.getConverterUrl())) {
            return parseEmbedded(source);
        }
        Map<String, Object> payload = Map.of(
            "sourcePath", source.toString(),
            "outputDir", source.getParent().toString()
        );
        ResponseEntity<Map> response = cadConverterRestOperations.postForEntity(
            properties.getConverterUrl().replaceAll("/$", "") + "/convert/building-dxf",
            payload,
            Map.class
        );
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("CAD 转换服务未返回有效结果");
        }
        return objectMapper.convertValue(response.getBody(), new TypeReference<>() { });
    }

    private Map<String, Object> parseEmbedded(Path source) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
            "python3",
            properties.getEmbeddedScript(),
            "--parse-file",
            source.toString(),
            "--output-dir",
            source.getParent().toString()
        ).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        if (!process.waitFor(10, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IllegalStateException("CAD 解析超过 10 分钟，任务已终止");
        }
        String text = new String(output, StandardCharsets.UTF_8);
        if (process.exitValue() != 0) {
            throw new IllegalStateException(text.isBlank() ? "CAD 解析进程失败" : text);
        }
        return objectMapper.readValue(text, new TypeReference<>() { });
    }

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
        while (current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
