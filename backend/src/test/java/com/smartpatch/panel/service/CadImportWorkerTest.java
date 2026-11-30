package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestOperations;

class CadImportWorkerTest {
    @Test void failureIsBoundToItsParseAttempt() {
        var service = mock(CadImportService.class);
        when(service.sourcePath(1L)).thenThrow(new IllegalStateException("missing"));
        var worker = new CadImportWorker(service, new CadImportProperties(), mock(RestOperations.class), new ObjectMapper());
        worker.parseAsync(1L, "attempt-a");
        verify(service).markFailed(1L, "attempt-a", "missing");
        verify(service, never()).markParsing(anyLong());
    }

    @Test void remoteConverterRequestHasExplicitJsonContentLength() {
        var service = mock(CadImportService.class);
        var rest = mock(RestOperations.class);
        var properties = new CadImportProperties();
        properties.setConverterUrl("http://cad-converter:8090");
        Path source = Path.of("/app/uploads/cad/job/source.dxf");
        when(service.sourcePath(1L)).thenReturn(source);
        when(service.manualRegions(1L)).thenReturn(List.of());
        when(service.recognitionRules(1L)).thenReturn(List.of(Map.of("sourcePattern", "WL#", "serviceType", "DATA")));
        when(service.publicOutputBase(1L)).thenReturn("/uploads/cad/job/");
        when(rest.postForEntity(eq("http://cad-converter:8090/convert/building-dxf"), any(), eq(Map.class)))
            .thenReturn(ResponseEntity.ok(Map.of("sheets", List.of())));

        new CadImportWorker(service, properties, rest, new ObjectMapper()).parseAsync(1L, "attempt-a");

        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(rest).postForEntity(eq("http://cad-converter:8090/convert/building-dxf"), request.capture(), eq(Map.class));
        HttpEntity<?> entity = (HttpEntity<?>) request.getValue();
        byte[] body = (byte[]) entity.getBody();
        assertEquals("application/json", entity.getHeaders().getContentType().toString());
        assertEquals(body.length, entity.getHeaders().getContentLength());
        assertTrue(new String(body, StandardCharsets.UTF_8).contains("sourcePath"));
        assertTrue(new String(body, StandardCharsets.UTF_8).contains("recognitionRules"));
        assertTrue(new String(body, StandardCharsets.UTF_8).contains("WL#"));
        verify(service).saveParseResult(1L, "attempt-a", Map.of("sheets", List.of()));
    }

    @Test void converterJsonErrorIsStoredWithoutRestTemplateNoise() {
        var service = mock(CadImportService.class);
        var rest = mock(RestOperations.class);
        var properties = new CadImportProperties();
        properties.setConverterUrl("http://cad-converter:8090");
        when(service.sourcePath(1L)).thenReturn(Path.of("/app/uploads/cad/job/source.dxf"));
        when(service.manualRegions(1L)).thenReturn(List.of());
        when(rest.postForEntity(any(String.class), any(), eq(Map.class))).thenThrow(HttpClientErrorException.create(
            HttpStatus.UNPROCESSABLE_ENTITY,
            "Unprocessable Entity",
            HttpHeaders.EMPTY,
            "{\"message\":\"转换请求参数超过限制\"}".getBytes(StandardCharsets.UTF_8),
            StandardCharsets.UTF_8
        ));

        new CadImportWorker(service, properties, rest, new ObjectMapper()).parseAsync(1L, "attempt-a");

        verify(service).markFailed(1L, "attempt-a", "CAD 转换服务拒绝请求：转换请求参数超过限制");
    }

    @Test void converterTimeoutsAreStoredForTheirParseAttempts() {
        var service = mock(CadImportService.class);
        var rest = mock(RestOperations.class);
        var properties = new CadImportProperties();
        properties.setConverterUrl("http://cad-converter:8090");
        when(service.sourcePath(1L)).thenReturn(Path.of("/app/uploads/cad/job/source.dxf"));
        String timeoutMessage = "CAD 解析超过 10 分钟，任务已终止。请按楼层或专业拆分 DXF 后重试。";
        when(rest.postForEntity(any(String.class), any(), eq(Map.class))).thenThrow(
            HttpServerErrorException.create(
                HttpStatus.GATEWAY_TIMEOUT, "Gateway Timeout", HttpHeaders.EMPTY,
                ("{\"message\":\"" + timeoutMessage + "\"}").getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8
            ),
            new ResourceAccessException("I/O error", new SocketTimeoutException("Read timed out"))
        );

        var worker = new CadImportWorker(service, properties, rest, new ObjectMapper());
        worker.parseAsync(1L, "attempt-a");
        worker.parseAsync(1L, "attempt-b");

        verify(service).markFailed(1L, "attempt-a", timeoutMessage);
        verify(service).markFailed(1L, "attempt-b", "连接 CAD 转换服务或等待响应超时，请稍后重试");
        verify(service, never()).saveParseResult(anyLong(), any(), any());
    }
}
