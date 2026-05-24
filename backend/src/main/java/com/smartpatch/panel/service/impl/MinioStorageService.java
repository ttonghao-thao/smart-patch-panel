package com.smartpatch.panel.service.impl;

import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.service.StorageService;
import java.io.IOException;
import org.springframework.web.multipart.MultipartFile;

/**
 * Reserved extension point for replacing local uploads with MinIO object storage.
 */
public class MinioStorageService implements StorageService {

    @Override
    public StoredFile store(MultipartFile file, String folder) throws IOException {
        throw new UnsupportedOperationException("MinIO storage is reserved for the next deployment phase.");
    }
}
