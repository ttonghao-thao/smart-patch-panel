package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.smartpatch.panel.config.StorageProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class UploadValidationServiceTest {

    private final StorageProperties properties = new StorageProperties();
    private final UploadValidationService service = new UploadValidationService(properties);

    @Test
    void acceptsAllowedImageFile() {
        MockMultipartFile file = new MockMultipartFile(
            "file",
            "floor.png",
            "image/png",
            new byte[] {1, 2, 3}
        );

        assertDoesNotThrow(() -> service.validateImage(file));
    }

    @Test
    void rejectsNonImageContentType() {
        MockMultipartFile file = new MockMultipartFile(
            "file",
            "floor.exe",
            "application/octet-stream",
            new byte[] {1, 2, 3}
        );

        assertThrows(ResponseStatusException.class, () -> service.validateImage(file));
    }

    @Test
    void rejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "floor.png", "image/png", new byte[0]);

        assertThrows(ResponseStatusException.class, () -> service.validateImage(file));
    }
}
