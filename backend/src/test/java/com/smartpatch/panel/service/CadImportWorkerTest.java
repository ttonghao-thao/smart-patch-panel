package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import java.io.RandomAccessFile;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestOperations;

class CadImportWorkerTest {
    @TempDir Path root;
    private final CadImportService imports = mock(CadImportService.class);
    private final CadParseQueue queue = mock(CadParseQueue.class);
    private final RestOperations rest = mock(RestOperations.class);
    private final CadRecognitionData data = new CadRecognitionData(mock(JdbcTemplate.class), new ObjectMapper(), new StorageProperties());
    private final CadParseQueue.Run run = new CadParseQueue.Run(8L, 1L, UUID.randomUUID().toString(),
        "UPLOADED", Map.of("recognitionRules", List.of(Map.of("sourcePattern", "WL#", "serviceType", "DATA"))), false);
    private final CadImportWorker worker = new CadImportWorker(imports, queue, data, new CadImportProperties(), rest, Runnable::run);

    @Test void sourceFailureIsBoundToItsParseAttempt() {
        when(imports.sourcePath(1L)).thenThrow(new IllegalStateException("missing"));
        worker.execute(run, root);
        verify(queue).fail(run, "missing");
        verifyNoInteractions(rest);
    }

    @Test void remoteV2RequestUsesThePersistedSnapshotAndHonorsContentLength() throws Exception {
        Path source = Files.createFile(root.resolve("source.dxf"));
        when(imports.sourcePath(1L)).thenReturn(source);
        when(imports.jobMetadata(1L)).thenReturn(Map.of("checksumSha256", "verified"));
        Files.writeString(root.resolve("result.json"),
            data.json(Map.of("schemaVersion", "2.0", "sheets", List.of(), "summary", Map.of("checksumSha256", "verified"))));
        when(rest.postForEntity(anyString(), any(), eq(Void.class))).thenReturn(ResponseEntity.ok().build());

        worker.execute(run, root);

        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(rest).postForEntity(endsWith("/convert/building-dxf"), request.capture(), eq(Void.class));
        HttpEntity<?> entity = (HttpEntity<?>) request.getValue();
        byte[] body = (byte[]) entity.getBody();
        assertEquals(body.length, entity.getHeaders().getContentLength());
        var sent = data.object(new String(body, StandardCharsets.UTF_8));
        assertEquals("2.0", sent.get("schemaVersion"));
        assertEquals(run.token(), sent.get("parseToken"));
        assertEquals(run.snapshot().get("recognitionRules"), sent.get("recognitionRules"));
        verify(queue).complete(eq(run), anyMap());
    }

    @Test void converterBusinessErrorIsStoredWithoutHttpClientNoise() throws Exception {
        when(imports.sourcePath(1L)).thenReturn(Files.createFile(root.resolve("source.dxf")));
        when(rest.postForEntity(anyString(), any(), eq(Void.class))).thenThrow(HttpClientErrorException.create(
            HttpStatus.UNPROCESSABLE_ENTITY, "Unprocessable", HttpHeaders.EMPTY,
            "{\"message\":\"转换参数不合法\"}".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        worker.execute(run, root);

        verify(queue).fail(run, "转换参数不合法");
    }

    @Test void recoveredResultOverAggregateBudgetIsRejectedBeforeReadingGeometry() throws Exception {
        Files.writeString(root.resolve("outcome.json"), "{\"status\":200}");
        Files.writeString(root.resolve("result.json"), data.json(Map.of("schemaVersion", "2.0",
            "summary", Map.of("checksumSha256", "verified"), "sheets", List.of(
                Map.of("key", "sheet-1", "geometryFileName", "geometry-001.json"),
                Map.of("key", "sheet-2", "geometryFileName", "geometry-002.json")))));
        for (String file : List.of("geometry-001.json", "geometry-002.json")) {
            try (var geometry = new RandomAccessFile(root.resolve(file).toFile(), "rw")) {
                geometry.setLength(CadRecognitionData.RESULT_LIMIT);
            }
        }
        when(imports.jobMetadata(1L)).thenReturn(Map.of("checksumSha256", "verified"));
        worker.execute(run, root);
        verify(queue).fail(run, "CAD 结构化成果合计超过 64 MiB，请按楼层或专业拆分");
        verify(queue, never()).complete(any(), anyMap());
        verifyNoInteractions(rest);
    }

    @Test void completedConverterTimeoutReleasesRunAndTransportTimeoutKeepsItClaimed() throws Exception {
        var source = Files.createFile(root.resolve("source.dxf"));
        when(imports.sourcePath(1L)).thenReturn(source);
        when(rest.postForEntity(anyString(), any(), eq(Void.class))).thenThrow(
            new ResourceAccessException("unknown outcome", new SocketTimeoutException("read timed out")));
        worker.execute(run, root);
        verify(queue, never()).fail(any(), anyString());
        verify(queue).progress(eq(run), argThat(stage -> "WAITING_FOR_CONVERTER".equals(stage.get("stage"))), isNull());

        Files.writeString(root.resolve("outcome.json"), "{\"status\":504,\"message\":\"CAD 进程组已终止\"}");
        worker.execute(run, root);

        verify(queue).fail(run, "CAD 进程组已终止");
        verify(queue, never()).complete(any(), anyMap());
    }
}
