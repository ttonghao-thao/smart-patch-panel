package com.smartpatch.panel.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    private String localPath = "./uploads";
    private long maxFileSizeBytes = 20L * 1024L * 1024L;
    // DTU application packages (protocol v3 4.9) carry backend and frontend, so they get their own limit.
    private long firmwareMaxFileSizeBytes = 64L * 1024L * 1024L;
    private List<String> allowedImageContentTypes = new ArrayList<>(
        List.of("image/png", "image/jpeg", "image/webp", "image/gif")
    );
    private List<String> allowedImageExtensions = new ArrayList<>(
        List.of("png", "jpg", "jpeg", "webp", "gif")
    );

    public String getLocalPath() {
        return localPath;
    }

    public void setLocalPath(String localPath) {
        this.localPath = localPath;
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public void setMaxFileSizeBytes(long maxFileSizeBytes) {
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public long getFirmwareMaxFileSizeBytes() {
        return firmwareMaxFileSizeBytes;
    }

    public void setFirmwareMaxFileSizeBytes(long firmwareMaxFileSizeBytes) {
        this.firmwareMaxFileSizeBytes = firmwareMaxFileSizeBytes;
    }

    public List<String> getAllowedImageContentTypes() {
        return allowedImageContentTypes;
    }

    public void setAllowedImageContentTypes(List<String> allowedImageContentTypes) {
        this.allowedImageContentTypes = allowedImageContentTypes;
    }

    public List<String> getAllowedImageExtensions() {
        return allowedImageExtensions;
    }

    public void setAllowedImageExtensions(List<String> allowedImageExtensions) {
        this.allowedImageExtensions = allowedImageExtensions;
    }
}
