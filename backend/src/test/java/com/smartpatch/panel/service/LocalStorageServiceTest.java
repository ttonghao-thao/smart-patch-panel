package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.service.impl.LocalStorageService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class LocalStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void storeReportsClearErrorWhenUploadDirectoryCannotBeCreated() throws Exception {
        Path fileInsteadOfDirectory = tempDir.resolve("uploads");
        Files.writeString(fileInsteadOfDirectory, "not a directory");
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(fileInsteadOfDirectory.toString());
        LocalStorageService service = new LocalStorageService(properties);
        MockMultipartFile file = new MockMultipartFile("file", "floor.png", "image/png", "x".getBytes());

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.store(file, "maps"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getStatusCode());
        assertTrue(error.getReason().contains("上传目录不可写"));
    }
}
