package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
import com.smartpatch.panel.config.CadImportProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestOperations;

@Service
public class CadImportWorker {
    private static final Logger LOG = LoggerFactory.getLogger(CadImportWorker.class);

    private final CadImportService imports;
    private final CadParseQueue queue;
    private final CadRecognitionData data;
    private final CadImportProperties properties;
    private final RestOperations http;
    private final Executor executor;
    private String stagedToken;
    private int stagedFloors;
    private final AtomicBoolean dispatching = new AtomicBoolean();

    public CadImportWorker(CadImportService imports, CadParseQueue queue, CadRecognitionData data,
                           CadImportProperties properties, RestOperations cadConverterRestOperations,
                           @Qualifier("cadImportExecutor") Executor executor) {
        this.imports = imports;
        this.queue = queue;
        this.data = data;
        this.properties = properties;
        this.http = cadConverterRestOperations;
        this.executor = executor;
    }

    @Scheduled(fixedDelay = 1000)
    public void poll() {
        CadParseQueue.Run run = dispatching.get() ? queue.active() : queue.claimOrResume();
        if (run == null) {
            return;
        }
        try {
            Path directory = data.runDirectory(run.jobId(), run.token());
            if (run.cancelled() && !Files.exists(directory.resolve("cancel"))) {
                Files.writeString(directory.resolve("cancel"), "cancel");
            }
            Map<String, Object> stage = readStatus(directory, "progress.json");
            Map<String, Object> heartbeat = readStatus(directory, "heartbeat.json");
            if (heartbeat.get("peakMemoryMb") instanceof Number peak && peak.doubleValue() > 0 && !stage.isEmpty()) {
                stage.put("peakMemoryMb", peak);
            }
            queue.progress(run, stage, heartbeat.get("epochMs") instanceof Number n ? Instant.ofEpochMilli(n.longValue()) : null);
            try {
                stageCompleted(run, directory, stage);
            } catch (IOException | RuntimeException failure) {
                LOG.warn("CAD floor checkpoint deferred job={} run={} reason={}", run.jobId(), run.id(), FailureDetails.describe(failure));
            }
            if (dispatching.compareAndSet(false, true)) {
                try {
                    executor.execute(() -> {
                        try {
                            execute(run, directory);
                        } finally {
                            dispatching.set(false);
                        }
                    });
                } catch (java.util.concurrent.RejectedExecutionException closing) {
                    dispatching.set(false);
                }
            }
        } catch (IOException error) {
            LOG.warn("Cannot access CAD run directory for job={}", run.jobId(), error);
        }
    }

    void execute(CadParseQueue.Run run, Path directory) {
        try {
            Map<String, Object> outcome = readStatus(directory, "outcome.json");
            if (outcome.get("status") instanceof Number n) {
                if (n.intValue() == 200) {
                    saveResult(run, directory);
                } else {
                    queue.fail(run, CadRecognitionData.text(outcome.get("message")));
                }
                return;
            }
            if (run.cancelled() && !Files.exists(directory.resolve("cancel"))) {
                Files.writeString(directory.resolve("cancel"), "cancel");
            }
            Path source = imports.sourcePath(run.jobId()).toRealPath();
            Map<String, Object> payload = new LinkedHashMap<>(run.snapshot());
            payload.remove("repairSheetId");
            payload.put("schemaVersion", "2.0");
            payload.put("jobId", Long.toString(run.jobId()));
            payload.put("parseToken", run.token());
            payload.put("sourcePath", source.toString());
            payload.put("outputDir", directory.toString());
            byte[] request = data.json(payload).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setContentLength(request.length);
            http.postForEntity(converter("/convert/building-dxf"), new HttpEntity<>(request, headers), Void.class);
            saveResult(run, directory);
        } catch (HttpStatusCodeException error) {
            LOG.warn("CAD converter rejected jobId={} runId={} status={}", run.jobId(), run.id(), error.getStatusCode());
            // A surviving converter (or another Backend) can still hold the run. Leave it claimed.
            if (error.getStatusCode().value() == 503) {
                unavailable(run, directory);
                return;
            }
            Map<String, Object> outcome = readStatus(directory, "outcome.json");
            if (error.getStatusCode().is5xxServerError() && outcome.isEmpty()) {
                unavailable(run, directory);
                return;
            }
            String response = error.getResponseBodyAsString();
            String message;
            try {
                message = CadRecognitionData.text(data.object(response).get("message"));
            } catch (RuntimeException invalidBody) {
                message = "";
            }
            queue.fail(run, message.isBlank() ? "转换器拒绝本次 CAD 识别" : message);
        } catch (ResourceAccessException unavailable) {
            LOG.warn("CAD converter unreachable jobId={} runId={} exception={}",
                run.jobId(), run.id(), FailureDetails.describe(unavailable));
            // Request outcome is unknown. Reattach to the same token rather than advancing the FIFO.
            unavailable(run, directory);
        } catch (Exception error) {
            LOG.warn("CAD run failed jobId={} runId={} exception={}", run.jobId(), run.id(), FailureDetails.describe(error));
            String message = error.getMessage();
            if (run.repair()) {
                message = error instanceof org.springframework.web.server.ResponseStatusException status
                    ? status.getReason() : "底图修复失败，请核对源文件和转换结果，原复核内容已保留";
            }
            queue.fail(run, message == null ? "读取或保存 CAD 识别结果失败" : message);
        }
    }

    private void unavailable(CadParseQueue.Run run, Path directory) {
        if (queue.leaseExpired(run)) {
            Map<String, Object> heartbeat = readStatus(directory, "heartbeat.json");
            if (!(heartbeat.get("epochMs") instanceof Number n) || n.longValue() < System.currentTimeMillis() - 5000) {
                try {
                    // Fence late HTTP requests before ending the database run. The shared converter
                    // lease prevents another group from starting until the fenced process releases it.
                    Files.writeString(directory.resolve("cancel"), "expired lease");
                    queue.fail(run, "CAD 转换服务心跳长期失联，已停止恢复，请检查转换服务后重试");
                    return;
                } catch (IOException error) {
                    LOG.warn("无法阻止失联的 CAD 运行重新启动，保留运行槽 job={}", run.jobId(), error);
                }
            }
        }
        Map<String, Object> stage = readStatus(directory, "progress.json");
        stage = new LinkedHashMap<>(stage);
        stage.putIfAbsent("stage", "WAITING_FOR_CONVERTER");
        stage.putIfAbsent("message", "正在等待转换服务恢复，将继续使用同一执行记录");
        queue.progress(run, stage, null);
    }

    private void saveResult(CadParseQueue.Run run, Path directory) throws IOException {
        Path resultFile = data.resultArtifact(directory, "result.json", "result\\.json");
        Map<String, Object> result = data.readResult(resultFile);
        prepareSheets(run, directory, result);
        queue.progress(run, readStatus(directory, "progress.json"), null);
        queue.complete(run, result);
    }

    private void stageCompleted(CadParseQueue.Run run, Path directory, Map<String, Object> stage) throws IOException {
        if (run.local() || run.repair() || run.cancelled() || !(stage.get("readyFloors") instanceof Number ready)) return;
        if (!run.token().equals(stagedToken)) {
            stagedToken = run.token();
            stagedFloors = 0;
        }
        while (stagedFloors < Math.min(ready.intValue(), 80)) {
            String name = "ready-%03d.json".formatted(stagedFloors + 1);
            var result = data.readResult(data.resultArtifact(directory, name, "ready-[0-9]{3}[.]json"));
            prepareSheets(run, directory, result);
            imports.stageFloor(run.jobId(), run.token(), result);
            stagedFloors++;
        }
    }

    private void prepareSheets(CadParseQueue.Run run, Path directory, Map<String, Object> result) throws IOException {
        if (!"2.0".equals(result.get("schemaVersion"))) {
            throw new IOException("CAD 转换器版本与 V2 协议不一致");
        }
        Map<String, Object> source = imports.jobMetadata(run.jobId());
        if (!(result.get("summary") instanceof Map<?, ?> summary) || !source.get("checksumSha256").equals(summary.get("checksumSha256"))) {
            throw new IOException("CAD 原始文件校验值已变化");
        }
        String repairKey = run.repair() ? CadRecognitionData.text(imports.repairableSheet(
            run.jobId(), ((Number) run.snapshot().get("repairSheetId")).longValue()).get("sheet_key")) : null;
        for (var sheet : CadRecognitionData.rows(result.get("sheets"))) {
            if (repairKey != null && !repairKey.equals(sheet.get("key"))) continue;
            Map<String, Object> geometry = data.geometryFile(directory, sheet);
            if (run.local()) {
                result.put("selection", run.snapshot().get("selection"));
                result.put("candidateDiff", imports.diffCandidates(run.jobId(), sheet, geometry));
                result.put("reparseDiff", imports.localRecognitionDiff(run.jobId(), sheet, geometry, run.snapshot().get("selection")));
                continue;
            }
            for (String key : java.util.List.of("rooms", "points", "assets", "symbols", "routes", "topologyCandidates", "topology")) {
                sheet.put(key, geometry.get(key));
            }
            Path preview = data.resultArtifact(directory, sheet.get("previewFileName"), "sheet-[0-9]{3}\\.svg");
            Path parent = imports.sourcePath(run.jobId()).toRealPath().getParent();
            Path publicDirectory = parent.resolve(run.token());
            Files.createDirectories(publicDirectory);
            if (!publicDirectory.equals(publicDirectory.toRealPath())) {
                throw new IOException("CAD 预览目录无效");
            }
            Path target = publicDirectory.resolve(preview.getFileName());
            if (!Files.exists(target)) {
                Path temporary = Files.createTempFile(publicDirectory, ".preview-", ".tmp");
                try {
                    Files.copy(preview, temporary, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
            sheet.put("previewUrl", imports.publicOutputBase(run.jobId()) + run.token() + "/" + preview.getFileName());
        }
    }

    private Map<String, Object> readStatus(Path directory, String name) {
        Path path = directory.resolve(name);
        try {
            return Files.isRegularFile(path) && Files.size(path) < 128 * 1024 ? data.object(Files.readString(path)) : Map.of();
        } catch (IOException | IllegalStateException notReady) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> capabilities() {
        try {
            Map<String, Object> status = http.getForObject(converter("/health"), Map.class);
            if (status == null || !"2.0".equals(status.get("schemaVersion"))) {
                return Map.of("status", "unavailable");
            }
            return status;
        } catch (org.springframework.web.client.RestClientException error) {
            return Map.of("status", "unavailable");
        }
    }

    private String converter(String route) {
        return properties.getConverterUrl().replaceAll("/+$", "") + route;
    }
}
