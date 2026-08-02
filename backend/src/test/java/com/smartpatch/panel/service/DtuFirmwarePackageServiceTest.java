package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartpatch.panel.config.StorageProperties;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class DtuFirmwarePackageServiceTest {

    @TempDir
    private Path uploads;

    @Test
    void parsesZipManifestVerifiesChecksumAndStoresBinWithPublicUrl() throws Exception {
        byte[] firmware = "firmware-image-v123".getBytes(StandardCharsets.UTF_8);
        String checksum = checksum("SHA-256", firmware);
        String yaml = """
            firmware_version: v1.2.3
            checksum: %s
            checksum_type: SHA256
            force_upgrade: true
            """.formatted(checksum);
        MockMultipartFile file = new MockMultipartFile(
            "file",
            "dtu-fw.zip",
            "application/zip",
            zip(yaml, firmware)
        );
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(uploads.toString());
        DtuFirmwarePackageService service = new DtuFirmwarePackageService(properties);

        DtuFirmwarePackageService.FirmwarePackage result = service.parseAndStore(file, "https://nms.example.com");

        assertThat(result.firmwareVersion()).isEqualTo("v1.2.3");
        assertThat(result.checksum()).isEqualTo(checksum);
        assertThat(result.checksumType()).isEqualTo("SHA256");
        assertThat(result.forceUpgrade()).isTrue();
        assertThat(result.fileSize()).isEqualTo(firmware.length);
        assertThat(result.relativeUrl()).startsWith("/uploads/firmware/");
        assertThat(result.firmwareUrl()).startsWith("https://nms.example.com/uploads/firmware/");
        assertThat(Files.exists(uploads.resolve(result.relativeUrl().replace("/uploads/", "")))).isTrue();
    }

    @Test
    void rejectsInvalidForceUpgradeInsteadOfSilentlyTreatingItAsFalse() throws Exception {
        byte[] firmware = "firmware-image".getBytes(StandardCharsets.UTF_8);
        String yaml = """
            firmware_version: v1.2.4
            checksum: %s
            checksum_type: SHA256
            force_upgrade: maybe
            """.formatted(checksum("SHA-256", firmware));
        MockMultipartFile file = new MockMultipartFile("file", "dtu-fw.zip", "application/zip", zip(yaml, firmware));
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(uploads.toString());

        assertThatThrownBy(() -> new DtuFirmwarePackageService(properties).parseAndStore(file, "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                assertThat(error.getReason()).contains("force_upgrade")
            );
    }

    private byte[] zip(String yaml, byte[] firmware) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("manifest.yml"));
            zip.write(yaml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("firmware.bin"));
            zip.write(firmware);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private String checksum(String algorithm, byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        return HexFormat.of().formatHex(digest.digest(bytes));
    }
}
