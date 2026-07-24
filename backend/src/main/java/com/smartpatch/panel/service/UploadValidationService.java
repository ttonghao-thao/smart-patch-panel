package com.smartpatch.panel.service;

import com.smartpatch.panel.config.StorageProperties;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class UploadValidationService {

    private final StorageProperties storageProperties;

    public void validateImage(MultipartFile file) {
        validateBasicFile(file);
        String contentType = file.getContentType();
        if (!StringUtils.hasText(contentType)
            || !storageProperties.getAllowedImageContentTypes().contains(contentType.toLowerCase(Locale.ROOT))) {
            throw badRequest("仅支持 PNG、JPG、JPEG、WEBP、GIF 图片");
        }

        String originalName = file.getOriginalFilename();
        String extension = StringUtils.getFilenameExtension(originalName == null ? "" : originalName);
        if (!StringUtils.hasText(extension)
            || !storageProperties.getAllowedImageExtensions().contains(extension.toLowerCase(Locale.ROOT))) {
            throw badRequest("图片文件扩展名不被允许");
        }
    }

    public void validateFloorPlan(MultipartFile file) {
        validateBasicFile(file);
        String contentType = file.getContentType();
        String originalName = file.getOriginalFilename();
        String extension = StringUtils.getFilenameExtension(originalName == null ? "" : originalName);
        String normalizedExtension = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        boolean allowedExtension = "png".equals(normalizedExtension)
            || "jpg".equals(normalizedExtension)
            || "jpeg".equals(normalizedExtension);
        boolean allowedContentType = "image/png".equalsIgnoreCase(contentType)
            || "image/jpeg".equalsIgnoreCase(contentType);
        if (!allowedExtension || !allowedContentType) {
            throw badRequest("楼层地图仅支持 JPG、JPEG、PNG 图片");
        }
    }

    private void validateBasicFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw badRequest("上传文件不能为空");
        }
        if (file.getSize() > storageProperties.getMaxFileSizeBytes()) {
            throw badRequest("上传文件超过大小限制");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
