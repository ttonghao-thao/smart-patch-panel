package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.CadImportService;
import com.smartpatch.panel.service.CadImportWorker;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;

class CadImportControllerTest {

    @Test
    void rejectedRetryDoesNotDispatchOrMarkPublishedJobFailed() {
        CadImportService service = mock(CadImportService.class);
        CadImportWorker worker = mock(CadImportWorker.class);
        when(service.markParsing(9L)).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> new CadImportController(service, worker).retry(9L));
        org.mockito.Mockito.verifyNoInteractions(worker);
        org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).markFailed(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void fullQueueOnlyFailsTheClaimedAttempt() {
        CadImportService service = mock(CadImportService.class);
        CadImportWorker worker = mock(CadImportWorker.class);
        when(service.markParsing(9L)).thenReturn("attempt-2");
        org.mockito.Mockito.doThrow(new org.springframework.core.task.TaskRejectedException("full")).when(worker).parseAsync(9L, "attempt-2");
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> new CadImportController(service, worker).retry(9L));
        verify(service).markFailed(9L, "attempt-2", "解析队列已满，请稍后重试");
    }

    @Test
    void uploadCreatesBuildingScopedJobBeforeStartingAsyncParse() throws Exception {
        CadImportService service = mock(CadImportService.class);
        CadImportWorker worker = mock(CadImportWorker.class);
        CadImportController controller = new CadImportController(service, worker);
        MockMultipartFile file = new MockMultipartFile(
            "file", "building.dxf", "application/dxf", "0\nSECTION\n".getBytes()
        );
        Principal principal = () -> "admin";
        when(service.create(3L, file, "admin")).thenReturn(Map.of(
            "id", 9L, "status", "UPLOADED", "buildingId", 3L
        ));
        when(service.markParsing(9L)).thenReturn("attempt-1");

        Map<String, Object> result = controller.upload(3L, file, principal);

        assertEquals("UPLOADED", result.get("status"));
        verify(service).create(3L, file, "admin");
        verify(worker).parseAsync(9L, "attempt-1");
    }

    @Test
    void publishDelegatesToTransactionalBusinessServiceWithOperator() {
        CadImportService service = mock(CadImportService.class);
        CadImportWorker worker = mock(CadImportWorker.class);
        CadImportController controller = new CadImportController(service, worker);
        when(service.publish(9L, 2L, "admin")).thenReturn(Map.of("id", 9L, "status", "PUBLISHED"));

        Map<String, Object> result = controller.publish(9L, 2L, () -> "admin");

        assertEquals("PUBLISHED", result.get("status"));
        verify(service).publish(9L, 2L, "admin");
    }

    @Test
    void writeEndpointsRequireAdministratorWhileReadsRequireLogin() throws Exception {
        PreAuthorize controllerRule = CadImportController.class.getAnnotation(PreAuthorize.class);
        PreAuthorize uploadRule = CadImportController.class
            .getMethod("upload", Long.class, org.springframework.web.multipart.MultipartFile.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize reviewRule = CadImportController.class
            .getMethod("review", Long.class, Map.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize publishRule = CadImportController.class
            .getMethod("publish", Long.class, Long.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize addRule = CadImportController.class
            .getMethod("addCandidate", Long.class, Map.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize registrationRule = CadImportController.class
            .getMethod("registerSheet", Long.class, Map.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize regionsRule = CadImportController.class
            .getMethod("regions", Long.class, Map.class, Principal.class)
            .getAnnotation(PreAuthorize.class);

        assertEquals("isAuthenticated()", controllerRule.value());
        assertTrue(uploadRule.value().contains("SUPER_ADMIN"));
        assertEquals(uploadRule.value(), reviewRule.value());
        assertEquals(uploadRule.value(), publishRule.value());
        assertEquals(uploadRule.value(), addRule.value());
        assertEquals(uploadRule.value(), registrationRule.value());
        assertEquals(uploadRule.value(), regionsRule.value());
        assertEquals(uploadRule.value(), CadImportController.class.getMethod("assistance", Long.class, Map.class).getAnnotation(PreAuthorize.class).value());
        assertEquals(uploadRule.value(), CadImportController.class.getMethod("adjustFloorCapacity", Long.class, Map.class, Principal.class).getAnnotation(PreAuthorize.class).value());
    }
}
