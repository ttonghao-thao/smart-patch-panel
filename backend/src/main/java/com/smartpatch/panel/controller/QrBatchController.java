package com.smartpatch.panel.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/qrcodes")
@RequiredArgsConstructor
public class QrBatchController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/info-points/{id}.png")
    public ResponseEntity<byte[]> infoPointQr(@PathVariable Long id) throws Exception {
        Map<String, Object> point = jdbcTemplate.queryForMap("select code from info_points where id = ?", id);
        String code = String.valueOf(point.get("code"));
        String url = "/mobile/info-points/" + code;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        QRCodeWriter writer = new QRCodeWriter();
        var matrix = writer.encode(url, BarcodeFormat.QR_CODE, 260, 260);
        MatrixToImageWriter.writeToStream(matrix, "PNG", bytes);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.IMAGE_PNG);
        headers.setContentDisposition(ContentDisposition.inline().filename(code + ".png").build());
        return ResponseEntity.ok().headers(headers).body(bytes.toByteArray());
    }

    @PostMapping("/batches/download")
    public ResponseEntity<byte[]> download(@RequestBody Map<String, Object> payload) throws Exception {
        String module = String.valueOf(payload.getOrDefault("module", "asset"));
        @SuppressWarnings("unchecked")
        List<String> codes = (List<String>) payload.getOrDefault("codes", List.of("SPP-DEMO"));

        jdbcTemplate.update(
            "insert into qr_batch_jobs(module, status, item_count, file_name, operator_name) values (?, 'SUCCESS', ?, ?, 'system')",
            module,
            codes.size(),
            module + "-qrcodes.zip"
        );

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            QRCodeWriter writer = new QRCodeWriter();
            for (String code : codes) {
                zip.putNextEntry(new ZipEntry(code + ".png"));
                var matrix = writer.encode("/mobile/info-points/" + code, BarcodeFormat.QR_CODE, 240, 240);
                MatrixToImageWriter.writeToStream(matrix, "PNG", zip);
                zip.closeEntry();
            }
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(ContentDisposition.attachment().filename(module + "-qrcodes.zip").build());
        return ResponseEntity.ok().headers(headers).body(bytes.toByteArray());
    }
}
