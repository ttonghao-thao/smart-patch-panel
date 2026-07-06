package com.smartpatch.panel.service.impl;

import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.service.StorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class LocalStorageService implements StorageService {

    private final StorageProperties storageProperties;

    @Override
    public StoredFile store(MultipartFile file, String folder) throws IOException {
        String safeFolder = normalizeFolder(folder);
        String originalName = StringUtils.cleanPath(file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename());
        String extension = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0) {
            extension = originalName.substring(dot).toLowerCase(Locale.ROOT);
        }

        String storedName = UUID.randomUUID() + extension;
        Path directory = Path.of(storageProperties.getLocalPath(), safeFolder).toAbsolutePath().normalize();
        try {
            Files.createDirectories(directory);
            Path target = directory.resolve(storedName).normalize();
            if (!target.startsWith(directory)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid upload path");
            }
            file.transferTo(target);
        } catch (IOException exception) {
            throw new ResponseStatusException(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "上传目录不可写，请检查 APP_UPLOAD_DIR 或 HOST_UPLOAD_DIR 挂载目录权限: " + directory,
                exception
            );
        }

        String url = "/uploads/" + safeFolder + "/" + storedName;
        return new StoredFile(originalName, url, file.getContentType(), file.getSize());
    }

    private String normalizeFolder(String folder) {
        if (!StringUtils.hasText(folder) || !folder.matches("[A-Za-z0-9_-]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid upload folder");
        }
        return folder;
    }
}
