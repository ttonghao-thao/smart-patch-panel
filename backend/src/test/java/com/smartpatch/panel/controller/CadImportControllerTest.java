package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.model.dto.CadCandidateDeletion;
import com.smartpatch.panel.service.CadImportService;
import com.smartpatch.panel.service.CadParseQueue;
import com.smartpatch.panel.service.CadRecognitionData;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;

class CadImportControllerTest {

    @Test
    void candidateDeletionRequiresAdministratorAndForwardsVersionAndOperator() throws Exception {
        var method = CadImportController.class.getMethod("deleteCandidate", Long.class, String.class, Long.class, Long.class, Principal.class);
        assertEquals("hasAnyRole('SUPER_ADMIN','ADMIN')", method.getAnnotation(PreAuthorize.class).value());
        var service = mock(CadImportService.class);
        var controller = new CadImportController(service, mock(CadParseQueue.class), mock(CadRecognitionData.class));
        controller.deleteCandidate(1L, "POINT", 2L, 4L, () -> "admin");
        verify(service).deleteCandidate(1L, "POINT", 2L, 4L, "admin");
    }

    @Test
    void batchCandidateDeletionRequiresAdministratorAndForwardsRequestAndOperator() throws Exception {
        assertEquals("hasAnyRole('SUPER_ADMIN','ADMIN')", CadImportController.class
            .getMethod("previewCandidateDeletion", Long.class, CadCandidateDeletion.class).getAnnotation(PreAuthorize.class).value());
        assertEquals("hasAnyRole('SUPER_ADMIN','ADMIN')", CadImportController.class
            .getMethod("deleteCandidates", Long.class, CadCandidateDeletion.class, Principal.class).getAnnotation(PreAuthorize.class).value());
        var service = mock(CadImportService.class);
        var request = new CadCandidateDeletion(4L, List.of(new CadCandidateDeletion.Item(CadCandidateDeletion.Kind.ROOM, 2L)));
        var controller = new CadImportController(service, mock(CadParseQueue.class), mock(CadRecognitionData.class));
        controller.deleteCandidates(1L, request, () -> "admin");
        verify(service).deleteCandidates(1L, request, "admin");
        controller.previewCandidateDeletion(1L, request);
        verify(service).previewCandidateDeletion(1L, request);
    }

    @Test
    void rejectedRetryKeepsPublishedState() {
        CadImportService service = mock(CadImportService.class);
        CadParseQueue queue = mock(CadParseQueue.class);
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT))
            .when(queue).retry(9L, "admin", null);
        var controller = new CadImportController(service, queue, mock(CadRecognitionData.class));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> controller.retry(9L, null, () -> "admin"));
        org.mockito.Mockito.verifyNoInteractions(service);
    }

    @Test
    void fullQueueRejectsUploadBeforeStoringAnUntrackedJob() throws Exception {
        CadImportService service = mock(CadImportService.class);
        CadParseQueue queue = mock(CadParseQueue.class);
        var file = new MockMultipartFile("file", "building.dxf", "application/dxf", "0\nSECTION\n".getBytes());
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE))
            .when(queue).upload(3L, file, "admin", null);
        var controller = new CadImportController(service, queue, mock(CadRecognitionData.class));
        var error = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> controller.upload(3L, file, null, () -> "admin"));
        assertEquals(503, error.getStatusCode().value());
        org.mockito.Mockito.verifyNoInteractions(service);
    }

    @Test
    void uploadReturnsBuildingScopedJobFromAtomicQueueAdmission() throws Exception {
        CadImportService service = mock(CadImportService.class);
        CadParseQueue queue = mock(CadParseQueue.class);
        var controller = new CadImportController(service, queue, mock(CadRecognitionData.class));
        var file = new MockMultipartFile("file", "building.dxf", "application/dxf", "0\nSECTION\n".getBytes());
        when(queue.upload(3L, file, "admin", null)).thenReturn(Map.of("id", 9L, "buildingId", 3L, "status", "QUEUED"));

        Map<String, Object> result = controller.upload(3L, file, null, () -> "admin");

        assertEquals("QUEUED", result.get("status"));
        assertEquals(3L, result.get("buildingId"));
        verify(queue).upload(3L, file, "admin", null);
    }

    @Test
    void publishDelegatesToTransactionalBusinessServiceWithOperator() {
        CadImportService service = mock(CadImportService.class);
        var controller = new CadImportController(service, mock(CadParseQueue.class), mock(CadRecognitionData.class));
        when(service.publish(9L, 2L, "admin", Map.of(), 21L)).thenReturn(Map.of("id", 9L, "status", "PUBLISHED"));

        Map<String, Object> result = controller.publish(9L, 2L, 21L, null, () -> "admin");

        assertEquals("PUBLISHED", result.get("status"));
        verify(service).publish(9L, 2L, "admin", Map.of(), 21L);
    }

    @Test
    void writeEndpointsRequireAdministratorWhileReadsRequireLogin() throws Exception {
        PreAuthorize controllerRule = CadImportController.class.getAnnotation(PreAuthorize.class);
        PreAuthorize uploadRule = CadImportController.class
            .getMethod("upload", Long.class, org.springframework.web.multipart.MultipartFile.class, java.util.List.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize reviewRule = CadImportController.class
            .getMethod("review", Long.class, Map.class, Principal.class)
            .getAnnotation(PreAuthorize.class);
        PreAuthorize publishRule = CadImportController.class
            .getMethod("publish", Long.class, Long.class, Long.class, Map.class, Principal.class)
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
        assertEquals(uploadRule.value(), CadImportController.class.getMethod("cancel", Long.class, Principal.class).getAnnotation(PreAuthorize.class).value());
        assertEquals(uploadRule.value(), CadImportController.class.getMethod("recognizeRegion", Long.class, Map.class, Principal.class).getAnnotation(PreAuthorize.class).value());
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
