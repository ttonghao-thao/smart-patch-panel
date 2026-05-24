package com.smartpatch.panel.service;

import com.smartpatch.panel.model.dto.StoredFile;
import java.io.IOException;
import org.springframework.web.multipart.MultipartFile;

public interface StorageService {

    StoredFile store(MultipartFile file, String folder) throws IOException;
}
