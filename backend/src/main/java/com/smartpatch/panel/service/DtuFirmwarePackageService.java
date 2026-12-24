package com.smartpatch.panel.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.StorageProperties;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stores the application package that protocol v3 4.9 expects: a .tar.gz holding
 * firmware/firmware.json, backend/** and frontend/dist/**. The DTU unpacks and validates the
 * package itself, so the platform only reads the version and serves the archive unchanged.
 */
@Service
@RequiredArgsConstructor
public class DtuFirmwarePackageService {

    private static final String FIRMWARE_FOLDER = "firmware";
    private static final String FIRMWARE_JSON = "firmware/firmware.json";
    private static final long MAX_FIRMWARE_JSON_BYTES = 64 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final StorageProperties storageProperties;

    // The archive is scanned until firmware.json is found; these bound a crafted package meanwhile.
    private long maxScannedBytes = 256L * 1024 * 1024;
    private int maxScannedEntries = 20000;

    void setScanLimits(long maxScannedBytes, int maxScannedEntries) {
        this.maxScannedBytes = maxScannedBytes;
        this.maxScannedEntries = maxScannedEntries;
    }

    public FirmwarePackage parseAndStore(MultipartFile file, String publicBaseUrl) throws IOException {
        validateUpload(file);
        String baseUrl = normalizeBaseUrl(publicBaseUrl);

        Path directory = Path.of(storageProperties.getLocalPath(), FIRMWARE_FOLDER).toAbsolutePath().normalize();
        Files.createDirectories(directory);
        // The version is not known before the archive is read, so the stored name carries a random id only.
        String fileName = "dtu-" + UUID.randomUUID() + ".tar.gz";
        Path target = directory.resolve(fileName).normalize();
        if (!target.startsWith(directory)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid firmware upload path");
        }
        String checksum;
        String firmwareVersion;
        try {
            checksum = store(file.getInputStream(), target);
            firmwareVersion = readFirmwareVersion(target);
        } catch (IOException | RuntimeException error) {
            // A rejected or unreadable package never leaves a downloadable file behind.
            Files.deleteIfExists(target);
            throw error;
        }

        String relativeUrl = "/uploads/" + FIRMWARE_FOLDER + "/" + fileName;
        return new FirmwarePackage(
            firmwareVersion,
            baseUrl + relativeUrl,
            relativeUrl,
            Files.size(target),
            checksum,
            "SHA256",
            false
        );
    }

    private void validateUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包不能为空");
        }
        if (file.getSize() > storageProperties.getFirmwareMaxFileSizeBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包超过大小限制");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".tar.gz")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包必须是 .tar.gz 文件");
        }
    }

    // Streams the upload to disk while hashing it, so the package is never held in memory.
    private String store(InputStream source, Path target) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
        long limit = storageProperties.getFirmwareMaxFileSizeBytes();
        long total = 0;
        byte[] buffer = new byte[8192];
        int read;
        try (DigestInputStream in = new DigestInputStream(source, digest);
             OutputStream out = Files.newOutputStream(target)) {
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包超过大小限制");
                }
                out.write(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private String readFirmwareVersion(Path archive) {
        try (TarArchiveInputStream tar = new TarArchiveInputStream(new GzipCompressorInputStream(
                new BufferedInputStream(Files.newInputStream(archive)), true))) {
            long scanned = 0;
            int entries = 0;
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                if (++entries > maxScannedEntries) {
                    throw invalidPackage("固件包条目过多，未能读取版本信息");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                if (FIRMWARE_JSON.equals(normalizedEntryName(entry.getName()))) {
                    return firmwareVersion(readFirmwareJson(tar));
                }
                scanned += Math.max(0, entry.getSize());
                if (scanned > maxScannedBytes) {
                    throw invalidPackage("固件包超过可扫描大小，未能读取版本信息");
                }
            }
        } catch (IOException error) {
            throw invalidPackage("固件包不是有效的 .tar.gz 文件");
        }
        throw invalidPackage("固件包中未找到 firmware/firmware.json");
    }

    // Archives packed from the package root may prefix member names with "./".
    private static String normalizedEntryName(String name) {
        String normalized = name;
        while (normalized.startsWith("./") || normalized.startsWith("/")) {
            normalized = normalized.substring(normalized.startsWith("./") ? 2 : 1);
        }
        return normalized;
    }

    private byte[] readFirmwareJson(InputStream in) throws IOException {
        byte[] content = in.readNBytes((int) MAX_FIRMWARE_JSON_BYTES + 1);
        if (content.length > MAX_FIRMWARE_JSON_BYTES) {
            throw invalidPackage("firmware/firmware.json 超过大小限制");
        }
        return content;
    }

    private String firmwareVersion(byte[] content) {
        JsonNode root;
        try {
            root = JSON.readTree(new String(content, StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw invalidPackage("firmware/firmware.json 不是合法的 JSON");
        }
        JsonNode version = root == null ? null : root.get("firmware_version");
        if (version == null || version.isNull()) {
            version = root == null ? null : root.get("version");
        }
        if (version == null || !version.isTextual() || !StringUtils.hasText(version.textValue())
            || version.textValue().length() > 128) {
            throw invalidPackage("firmware/firmware.json 缺少有效的版本字段（firmware_version 或 version）");
        }
        return version.textValue().trim();
    }

    private static ResponseStatusException invalidPackage(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private String normalizeBaseUrl(String value) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载基准地址不能为空");
        }
        String base = value.trim();
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载地址格式不合法", error);
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
            || !StringUtils.hasText(uri.getHost())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载地址必须使用 http 或 https");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public record FirmwarePackage(
        String firmwareVersion,
        String firmwareUrl,
        String relativeUrl,
        long fileSize,
        String checksum,
        String checksumType,
        boolean forceUpgrade
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("firmwareVersion", firmwareVersion);
            result.put("firmwareUrl", firmwareUrl);
            result.put("relativeUrl", relativeUrl);
            result.put("fileSize", fileSize);
            result.put("checksum", checksum);
            result.put("checksumType", checksumType);
            result.put("forceUpgrade", forceUpgrade);
            return result;
        }
    }
}
