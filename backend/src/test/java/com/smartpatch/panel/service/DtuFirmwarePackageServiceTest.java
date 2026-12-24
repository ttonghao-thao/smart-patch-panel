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
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class DtuFirmwarePackageServiceTest {

    @TempDir
    private Path uploads;

    @Test
    void storesTarGzWithVersionFromFirmwareJsonAndSha256OfTheWholePackage() throws Exception {
        byte[] backend = "backend-app".getBytes(StandardCharsets.UTF_8);
        byte[] archive = tarGz(new Member("firmware/firmware.json", "{\"firmware_version\": \"v1.0.4\"}"),
            new Member("backend/app.py", backend), new Member("frontend/dist/index.html", "<html></html>"));

        DtuFirmwarePackageService.FirmwarePackage result = service(64).parseAndStore(
            upload("firmware-v1.0.4.tar.gz", archive), "https://nms.example.com/");

        assertThat(result.firmwareVersion()).isEqualTo("v1.0.4");
        assertThat(result.checksumType()).isEqualTo("SHA256");
        assertThat(result.checksum()).isEqualTo(checksum("SHA-256", archive));
        assertThat(result.fileSize()).isEqualTo(archive.length);
        assertThat(result.forceUpgrade()).isFalse();
        assertThat(result.relativeUrl()).startsWith("/uploads/firmware/").endsWith(".tar.gz");
        assertThat(result.firmwareUrl()).isEqualTo("https://nms.example.com" + result.relativeUrl());
        Path stored = uploads.resolve(result.relativeUrl().replace("/uploads/", ""));
        assertThat(Files.readAllBytes(stored)).isEqualTo(archive);
        assertThat(result.toMap()).containsEntry("firmwareVersion", "v1.0.4").containsEntry("fileSize", (long) archive.length);
    }

    @Test
    void acceptsRootPackedArchivesAndThePlainVersionKey() throws Exception {
        byte[] archive = tarGz(new Member("./firmware/firmware.json", "{\"version\": \"v1.0.5\"}"));

        DtuFirmwarePackageService.FirmwarePackage result = service(64).parseAndStore(
            upload("fw.tgz.tar.gz", archive), "https://nms.example.com");

        assertThat(result.firmwareVersion()).isEqualTo("v1.0.5");
    }

    @ParameterizedTest
    @MethodSource("invalidArchives")
    void rejectsInvalidPackagesWithoutLeavingAFile(String reason, byte[] archive) throws Exception {
        assertThatThrownBy(() -> service(64).parseAndStore(upload("firmware.tar.gz", archive), "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains(reason));
        assertThat(firmwareDirectory()).isEmptyDirectory();
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> invalidArchives() throws Exception {
        return Stream.of(
            org.junit.jupiter.params.provider.Arguments.of("未找到 firmware/firmware.json",
                tarGz(new Member("backend/app.py", "backend-app".getBytes(StandardCharsets.UTF_8)))),
            org.junit.jupiter.params.provider.Arguments.of("不是合法的 JSON",
                tarGz(new Member("firmware/firmware.json", "not json"))),
            org.junit.jupiter.params.provider.Arguments.of("缺少有效的版本字段",
                tarGz(new Member("firmware/firmware.json", "{\"firmware_version\": \"\"}"))),
            org.junit.jupiter.params.provider.Arguments.of("缺少有效的版本字段",
                tarGz(new Member("firmware/firmware.json", "{\"build\": 7}"))),
            org.junit.jupiter.params.provider.Arguments.of("超过大小限制",
                tarGz(new Member("firmware/firmware.json", "{\"firmware_version\": \"" + "v".repeat(70 * 1024) + "\"}")))
        );
    }

    @Test
    void stopsScanningOversizedOrCrowdedArchivesBeforeFirmwareJson() throws Exception {
        byte[] filler = new byte[300 * 1024];
        new java.util.Random(1).nextBytes(filler);
        byte[] archive = tarGz(new Member("backend/big.bin", filler), new Member("backend/big2.bin", filler),
            new Member("backend/app.py", filler), new Member("backend/lib.py", filler),
            new Member("firmware/firmware.json", "{\"firmware_version\": \"v1.0.4\"}"));

        DtuFirmwarePackageService crowded = service(64);
        crowded.setScanLimits(256L * 1024 * 1024, 3);
        assertThatThrownBy(() -> crowded.parseAndStore(upload("firmware.tar.gz", archive), "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains("条目过多"));
        DtuFirmwarePackageService oversized = service(64);
        oversized.setScanLimits(500L * 1024, 20000);
        assertThatThrownBy(() -> oversized.parseAndStore(upload("firmware.tar.gz", archive), "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains("可扫描大小"));
        assertThat(firmwareDirectory()).isEmptyDirectory();
    }

    @Test
    void rejectsFilesThatAreNotTarGzByNameAndByContent() throws Exception {
        assertThatThrownBy(() -> service(64).parseAndStore(upload("dtu-fw.zip", "zip".getBytes(StandardCharsets.UTF_8)),
            "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains(".tar.gz"));
        assertThatThrownBy(() -> service(64).parseAndStore(upload("firmware.tar.gz", "not an archive".getBytes(StandardCharsets.UTF_8)),
            "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains("有效的 .tar.gz"));
        assertThatThrownBy(() -> service(64).parseAndStore(upload("firmware.tar.gz", new byte[0]), "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains("不能为空"));
        assertThat(firmwareDirectory()).isEmptyDirectory();
    }

    @Test
    void appliesTheDedicatedFirmwareSizeLimit() throws Exception {
        byte[] incompressible = new byte[5 * 1024 * 1024];
        new java.util.Random(2).nextBytes(incompressible);
        byte[] archive = tarGz(new Member("backend/app.py", incompressible),
            new Member("firmware/firmware.json", "{\"firmware_version\": \"v1.0.4\"}"));

        assertThatThrownBy(() -> service(4).parseAndStore(upload("firmware.tar.gz", archive), "https://nms.example.com"))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getReason()).contains("大小限制"));
        assertThat(service(64).parseAndStore(upload("firmware.tar.gz", archive), "https://nms.example.com").fileSize())
            .isEqualTo(archive.length);
    }

    private DtuFirmwarePackageService service(long limitMegabytes) {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(uploads.toString());
        properties.setFirmwareMaxFileSizeBytes(limitMegabytes * 1024L * 1024L);
        return new DtuFirmwarePackageService(properties);
    }

    private Path firmwareDirectory() throws Exception {
        Path directory = uploads.resolve("firmware");
        Files.createDirectories(directory);
        return directory;
    }

    private static MockMultipartFile upload(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/gzip", content);
    }

    private record Member(String name, byte[] content) {
        Member(String name, String content) {
            this(name, content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static byte[] tarGz(Member... members) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new GZIPOutputStream(bytes))) {
            for (Member member : members) {
                TarArchiveEntry entry = new TarArchiveEntry(member.name());
                entry.setSize(member.content().length);
                tar.putArchiveEntry(entry);
                tar.write(member.content());
                tar.closeArchiveEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static String checksum(String algorithm, byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        return HexFormat.of().formatHex(digest.digest(bytes));
    }
}
