package com.smartpatch.panel.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestOperations;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CampusImport {
    private final CadImportService imports;
    private final CadImportProperties config;
    private final StorageProperties storage;
    private final RestOperations cadConverterRestOperations;
    private final CampusService plans;

    public long upload(String name, MultipartFile file, String layer, String actor, Long planId, long version) throws IOException {
        String format = imports.validateDxf(file);
        CampusRouting.check(layer.length() <= 255, "管线图层名称过长");
        String key = UUID.randomUUID().toString().replace("-", "");
        Path root = Path.of(storage.getLocalPath()).toAbsolutePath().normalize().resolve(".cad-runs/campus-sources");
        Files.createDirectories(root);
        Path src = root.resolve(key + ("DWG".equals(format) ? ".dwg" : ".dxf"));
        Path selection = root.resolve(key + ".layer");
        boolean saved = false;
        try {
            file.transferTo(src);
            Files.writeString(selection, layer.strip());
            String url = config.getConverterUrl().replaceAll("/+$", "") + "/convert/campus/" + src.getFileName();
            JsonNode geometry = cadConverterRestOperations.postForObject(url, null, JsonNode.class);
            CampusRouting.check(geometry != null && geometry.path("segments").isArray() && geometry.path("outlines").isArray()
                && geometry.path("bounds").size() == 4, "园区转换器未返回有效总图");
            long id = planId == null
                ? plans.create(name,file.getOriginalFilename(),src.getFileName().toString(),geometry,actor)
                : plans.replace(planId,version,file.getOriginalFilename(),src.getFileName().toString(),geometry,actor);
            saved = true;
            return id;
        } catch (HttpStatusCodeException e) {
            int code = e.getStatusCode().value();
            if (code == 503) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "转换器正在处理图纸，请稍后再试");
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, switch (code) {
                case 504 -> "总图解析超时，请裁切图纸后重试";
                case 404 -> "无法访问园区图纸，请检查转换器版本及共享目录";
                default -> "无法解析总图，请检查管线图层、图元规模或导出标准 DXF";
            });
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "园区转换器不可用，请检查服务与共享目录");
        } finally {
            Files.deleteIfExists(selection);
            if (!saved) Files.deleteIfExists(src);
        }
    }
}
