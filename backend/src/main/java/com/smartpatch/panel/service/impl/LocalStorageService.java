package com.smartpatch.panel.service.impl;

import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.service.StorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class LocalStorageService implements StorageService {

    @Value("${app.storage.local-path:./uploads}")
    private String localPath;

    @Override
    public StoredFile store(MultipartFile file, String folder) throws IOException {
        String originalName = StringUtils.cleanPath(file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename());
        String extension = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0) {
            extension = originalName.substring(dot).toLowerCase(Locale.ROOT);
        }

        String storedName = UUID.randomUUID() + extension;
        Path directory = Path.of(localPath, folder).toAbsolutePath().normalize();
        Files.createDirectories(directory);
        Path target = directory.resolve(storedName).normalize();
        file.transferTo(target);

        String url = "/uploads/" + folder + "/" + storedName;
        return new StoredFile(originalName, url, file.getContentType(), file.getSize());
    }
}
