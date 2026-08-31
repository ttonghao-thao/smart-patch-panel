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

        Map<String, Object> result = controller.upload(3L, file, principal);

        assertEquals("UPLOADED", result.get("status"));
        verify(service).create(3L, file, "admin");
        verify(worker).parseAsync(9L);
    }

    @Test
    void publishDelegatesToTransactionalBusinessServiceWithOperator() {
        CadImportService service = mock(CadImportService.class);
        CadImportWorker worker = mock(CadImportWorker.class);
        CadImportController controller = new CadImportController(service, worker);
        when(service.publish(9L, "admin")).thenReturn(Map.of("id", 9L, "status", "PUBLISHED"));

        Map<String, Object> result = controller.publish(9L, () -> "admin");

        assertEquals("PUBLISHED", result.get("status"));
        verify(service).publish(9L, "admin");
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
            .getMethod("publish", Long.class, Principal.class)
            .getAnnotation(PreAuthorize.class);

        assertEquals("isAuthenticated()", controllerRule.value());
        assertTrue(uploadRule.value().contains("SUPER_ADMIN"));
        assertEquals(uploadRule.value(), reviewRule.value());
        assertEquals(uploadRule.value(), publishRule.value());
    }
}
