package com.smartpatch.panel.service;

import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import org.junit.jupiter.api.Test;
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
}
