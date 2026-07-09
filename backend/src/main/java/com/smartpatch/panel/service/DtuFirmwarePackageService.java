package com.smartpatch.panel.service;

import com.smartpatch.panel.config.StorageProperties;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class DtuFirmwarePackageService {

    private static final String FIRMWARE_FOLDER = "firmware";

    private final StorageProperties storageProperties;

    public FirmwarePackage parseAndStore(MultipartFile file, String publicBaseUrl) throws IOException {
        validateZip(file);
        ZipParts parts = readZip(file.getInputStream());
        Map<String, String> manifest = parseSimpleYaml(parts.yamlText());
        String firmwareVersion = required(manifest, "firmware_version");
        String checksum = required(manifest, "checksum");
        String checksumType = normalizeChecksumType(required(manifest, "checksum_type"));
        boolean forceUpgrade = booleanValue(manifest.get("force_upgrade"));
        String actualChecksum = checksum(checksumType, parts.binBytes());
        if (!actualChecksum.equalsIgnoreCase(checksum)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件校验和不匹配");
        }

        Path directory = Path.of(storageProperties.getLocalPath(), FIRMWARE_FOLDER).toAbsolutePath().normalize();
        Files.createDirectories(directory);
        String fileName = "dtu-" + safeFilePart(firmwareVersion) + "-" + UUID.randomUUID() + ".bin";
        Path target = directory.resolve(fileName).normalize();
        if (!target.startsWith(directory)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid firmware upload path");
        }
        Files.write(target, parts.binBytes());

        String relativeUrl = "/uploads/" + FIRMWARE_FOLDER + "/" + fileName;
        return new FirmwarePackage(
            firmwareVersion,
            normalizeBaseUrl(publicBaseUrl) + relativeUrl,
            relativeUrl,
            parts.binBytes().length,
            checksum,
            checksumType,
            forceUpgrade
        );
    }

    private void validateZip(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包不能为空");
        }
        if (file.getSize() > storageProperties.getMaxFileSizeBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包超过大小限制");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".zip")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件包必须是 .zip 文件");
        }
    }

    private ZipParts readZip(InputStream inputStream) throws IOException {
        String yamlText = null;
        byte[] binBytes = null;
        try (ZipInputStream zip = new ZipInputStream(inputStream)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if ((name.endsWith(".yml") || name.endsWith(".yaml")) && yamlText == null) {
                    yamlText = new String(readEntry(zip), StandardCharsets.UTF_8);
                } else if (name.endsWith(".bin") && binBytes == null) {
                    binBytes = readEntry(zip);
                }
                zip.closeEntry();
            }
        }
        if (!StringUtils.hasText(yamlText)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ZIP 包中未找到 .yml 或 .yaml 配置文件");
        }
        if (binBytes == null || binBytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ZIP 包中未找到 .bin 固件文件");
        }
        return new ZipParts(yamlText, binBytes);
    }

    private byte[] readEntry(ZipInputStream zip) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        zip.transferTo(out);
        return out.toByteArray();
    }

    private Map<String, String> parseSimpleYaml(String text) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int separator = trimmed.indexOf(':');
            if (separator <= 0) {
                continue;
            }
            String key = trimmed.substring(0, separator).trim();
            String value = trimmed.substring(separator + 1).trim();
            result.put(key, unquote(value));
        }
        return result;
    }

    private String unquote(String value) {
        if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private String required(Map<String, String> manifest, String key) {
        String value = manifest.get(key);
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "YAML 中缺少必填字段: " + key);
        }
        return value.trim();
    }

    private String normalizeChecksumType(String checksumType) {
        String value = checksumType.trim().toUpperCase(Locale.ROOT).replace("-", "");
        if (!"MD5".equals(value) && !"SHA256".equals(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "checksum_type 仅支持 MD5 或 SHA256");
        }
        return value;
    }

    private String checksum(String checksumType, byte[] bytes) {
        try {
            String algorithm = "SHA256".equals(checksumType) ? "SHA-256" : "MD5";
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unsupported checksum algorithm", e);
        }
    }

    private boolean booleanValue(String value) {
        return value != null && ("true".equalsIgnoreCase(value.trim()) || "1".equals(value.trim()));
    }

    private String safeFilePart(String value) {
        String safe = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "-");
        return StringUtils.hasText(safe) ? safe : "firmware";
    }

    private String normalizeBaseUrl(String value) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载基准地址不能为空");
        }
        String base = value.trim();
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载地址必须使用 http 或 https");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private record ZipParts(String yamlText, byte[] binBytes) {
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
