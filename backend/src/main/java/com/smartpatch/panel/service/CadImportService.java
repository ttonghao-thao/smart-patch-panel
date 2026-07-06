package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.StoredFile;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestOperations;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CadImportService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final StorageService storageService;
    private final RestOperations restOperations;
    private final CadDxfConverter dxfConverter;
    private final ObjectMapper objectMapper;
    private final CadImportProperties cadImportProperties;
    private final StorageProperties storageProperties;

    public Map<String, Object> upload(MultipartFile file, String targetType, Long targetId, String operatorName) throws IOException {
        validateUpload(file, targetType, targetId);
        StoredFile storedFile = storageService.store(file, "cad");
        String fileType = extension(storedFile.fileName()).toUpperCase(Locale.ROOT);
        String jobNo = "CAD-" + DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").format(LocalDateTime.now());
        Long id = jdbcTemplate.queryForObject(
            """
                insert into cad_import_jobs(job_no, file_name, file_type, storage_url, status, target_type, target_id, operator_name)
                values (?, ?, ?, ?, 'UPLOADED', ?, ?, ?)
                returning id
                """,
            Long.class,
            jobNo,
            storedFile.fileName(),
            fileType,
            storedFile.url(),
            normalizeTargetType(targetType),
            targetId,
            operatorName
        );
        return findById(id);
    }

    public Map<String, Object> page(int current, int size, String keyword) {
        int pageSize = Math.max(1, Math.min(size, 100));
        int offset = (Math.max(current, 1) - 1) * pageSize;
        String like = "%" + (keyword == null ? "" : keyword.trim()) + "%";
        boolean hasKeyword = StringUtils.hasText(keyword);
        String where = hasKeyword
            ? " where job_no ilike ? or file_name ilike ? or status ilike ? or target_type ilike ?"
            : "";
        Object[] params = hasKeyword ? new Object[] { like, like, like, like, pageSize, offset } : new Object[] { pageSize, offset };
        Object[] countParams = hasKeyword ? new Object[] { like, like, like, like } : new Object[] {};
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            "select * from cad_import_jobs" + where + " order by id desc limit ? offset ?",
            params
        );
        Long total = hasKeyword
            ? jdbcTemplate.queryForObject("select count(*) from cad_import_jobs" + where, Long.class, countParams)
            : jdbcTemplate.queryForObject("select count(*) from cad_import_jobs", Long.class);
        return Map.of(
            "records", records,
            "total", total == null ? 0L : total,
            "current", current,
            "size", pageSize
        );
    }

    public Map<String, Object> findById(Long id) {
        Map<String, Object> job = job(id);
        Map<String, Object> result = new LinkedHashMap<>(job);
        result.put("layers", layers(id));
        result.put("failures", failures(id));
        result.put("calibration", parseMap(job.get("calibration_json")));
        result.put("resultSummary", parseMap(job.get("result_summary_json")));
        return result;
    }

    public Map<String, Object> parse(Long id) {
        Map<String, Object> job = job(id);
        updateStatus(id, "PARSING", null);
        try {
            Map<String, Object> response = converter("/convert/parse", Map.of("filePath", sharedFilePath(job)));
            List<Map<String, Object>> converterLayers = mapList(response.get("layers"));
            jdbcTemplate.update("delete from cad_import_layers where job_id = ?", id);
            for (Map<String, Object> layer : converterLayers) {
                String layerName = String.valueOf(layer.getOrDefault("name", "未命名图层"));
                jdbcTemplate.update(
                    """
                        insert into cad_import_layers(job_id, cad_layer_name, entity_count, entity_types_json, bounds_json, selected)
                        values (?, ?, ?, ?, ?, false)
                        on conflict (job_id, cad_layer_name)
                        do update set entity_count = excluded.entity_count, entity_types_json = excluded.entity_types_json,
                                      bounds_json = excluded.bounds_json, updated_at = now()
                        """,
                    id,
                    layerName,
                    intValue(layer.get("entityCount")),
                    toJson(layer.get("entityTypes")),
                    toJson(layer.get("bounds"))
                );
            }
            updateStatus(id, "READY_FOR_MAPPING", null);
            return findById(id);
        } catch (RuntimeException error) {
            updateStatus(id, "FAILED", safeMessage(error));
            throw error;
        }
    }

    public Map<String, Object> updateLayers(Long id, Map<String, Object> payload) {
        job(id);
        List<Map<String, Object>> selectedLayers = mapList(payload.get("layers"));
        jdbcTemplate.update("update cad_import_layers set selected = false, target_gis_layer_id = null where job_id = ?", id);
        for (Map<String, Object> layer : selectedLayers) {
            String name = String.valueOf(layer.getOrDefault("cadLayerName", layer.getOrDefault("cad_layer_name", ""))).trim();
            if (!StringUtils.hasText(name)) {
                continue;
            }
            Object targetLayerId = layer.get("targetGisLayerId");
            jdbcTemplate.update(
                "update cad_import_layers set selected = ?, target_gis_layer_id = ?, updated_at = now() where job_id = ? and cad_layer_name = ?",
                Boolean.TRUE.equals(layer.getOrDefault("selected", true)),
                longOrNull(targetLayerId),
                id,
                name
            );
        }
        jdbcTemplate.update("update cad_import_jobs set selected_layers_json = ?, updated_at = now() where id = ?", toJson(selectedLayers), id);
        return findById(id);
    }

    public Map<String, Object> updateCalibration(Long id, Map<String, Object> payload) {
        job(id);
        jdbcTemplate.update("update cad_import_jobs set calibration_json = ?, updated_at = now() where id = ?", toJson(payload), id);
        return findById(id);
    }

    public Map<String, Object> convert(Long id) {
        Map<String, Object> job = job(id);
        List<Map<String, Object>> selected = layers(id).stream()
            .filter(layer -> Boolean.TRUE.equals(layer.get("selected")))
            .toList();
        if (selected.isEmpty()) {
            throw badRequest("请先选择要导入的 CAD 图层");
        }
        updateStatus(id, "CONVERTING", null);
        jdbcTemplate.update("delete from cad_import_failures where job_id = ?", id);
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("filePath", sharedFilePath(job));
        request.put("selectedLayers", selected.stream().map(layer -> layer.get("cad_layer_name")).toList());
        request.put("calibration", parseMap(job.get("calibration_json")));
        try {
            Map<String, Object> response = converter("/convert/dxf-to-geojson", request);
            List<Map<String, Object>> responseLayers = mapList(response.get("layers"));
            Map<String, Object> calibration = parseMap(job.get("calibration_json"));
            int importedFeatures = 0;
            for (Map<String, Object> responseLayer : responseLayers) {
                String layerName = String.valueOf(responseLayer.getOrDefault("name", ""));
                Map<String, Object> selectedLayer = selected.stream()
                    .filter(layer -> layerName.equals(String.valueOf(layer.get("cad_layer_name"))))
                    .findFirst()
                    .orElse(null);
                if (selectedLayer == null) {
                    continue;
                }
                Long gisLayerId = longOrNull(selectedLayer.get("target_gis_layer_id"));
                if (gisLayerId == null) {
                    gisLayerId = createGisLayer(job, layerName);
                    jdbcTemplate.update(
                        "update cad_import_layers set selected = true, target_gis_layer_id = ? where job_id = ? and cad_layer_name = ?",
                        gisLayerId,
                        id,
                        layerName
                    );
                }
                importedFeatures += writeFeatures(id, gisLayerId, layerName, responseLayer, calibration);
            }
            writeFailures(id, mapList(response.get("failures")));
            Map<String, Object> summary = Map.of(
                "layerCount", responseLayers.size(),
                "featureCount", importedFeatures,
                "failureCount", mapList(response.get("failures")).size()
            );
            jdbcTemplate.update(
                "update cad_import_jobs set status = 'SUCCESS', result_summary_json = ?, error_message = null, updated_at = now() where id = ?",
                toJson(summary),
                id
            );
            return findById(id);
        } catch (RuntimeException error) {
            updateStatus(id, "FAILED", safeMessage(error));
            throw error;
        }
    }

    public List<Map<String, Object>> failures(Long id) {
        return jdbcTemplate.queryForList("select * from cad_import_failures where job_id = ? order by id", id);
    }

    public Path artifactPath(Long id, String type) {
        Map<String, Object> job = job(id);
        if (!"original".equalsIgnoreCase(type)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "暂未生成该类型的 CAD 导入产物");
        }
        return Path.of(sharedFilePath(job));
    }

    private int writeFeatures(Long jobId, Long gisLayerId, String layerName, Map<String, Object> responseLayer, Map<String, Object> calibration) {
        Map<String, Object> collection = parseFeatureCollection(responseLayer.get("featureCollection"));
        List<Map<String, Object>> features = mapList(collection.get("features"));
        int count = 0;
        for (Map<String, Object> feature : features) {
            Map<String, Object> geometry = parseMap(feature.get("geometry"));
            if (geometry.isEmpty()) {
                recordFailure(jobId, layerName, feature, "缺少有效几何数据");
                continue;
            }
            Map<String, Object> transformedGeometry = transformGeometry(geometry, calibration);
            Map<String, Object> properties = parseMap(feature.get("properties"));
            String featureType = String.valueOf(properties.getOrDefault("entityType", geometry.getOrDefault("type", "CAD")));
            count++;
            jdbcTemplate.update(
                """
                    insert into gis_features(layer_id, feature_code, feature_name, feature_type, geometry_json, properties_json, source_entity_id, source_entity_type)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                gisLayerId,
                layerName + "-" + count,
                String.valueOf(properties.getOrDefault("label", layerName)),
                featureType,
                toJson(transformedGeometry),
                toJson(properties),
                null,
                "CAD_IMPORT"
            );
        }
        return count;
    }

    private Long createGisLayer(Map<String, Object> job, String layerName) {
        Long campusId = "CAMPUS".equalsIgnoreCase(String.valueOf(job.get("target_type"))) ? longOrNull(job.get("target_id")) : null;
        Long floorId = "FLOOR".equalsIgnoreCase(String.valueOf(job.get("target_type"))) ? longOrNull(job.get("target_id")) : null;
        String code = "CAD-" + job.get("id") + "-" + Math.abs(layerName.hashCode());
        return jdbcTemplate.queryForObject(
            """
                insert into gis_layers(campus_id, floor_id, layer_code, layer_name, layer_type, geometry_type, source_type, visible, editable, z_index, style_json)
                values (?, ?, ?, ?, 'CAD_VECTOR', 'MIXED', 'DXF', true, true, 20, ?)
                returning id
                """,
            Long.class,
            campusId,
            floorId,
            code,
            layerName,
            "{\"color\":\"#d97706\",\"width\":2}"
        );
    }

    private Map<String, Object> transformGeometry(Map<String, Object> geometry, Map<String, Object> calibration) {
        String type = String.valueOf(geometry.getOrDefault("type", ""));
        Object coordinates = geometry.get("coordinates");
        Map<String, Object> result = new LinkedHashMap<>(geometry);
        if ("Point".equalsIgnoreCase(type)) {
            result.put("coordinates", transformCoordinate(coordinates, calibration));
        } else if ("LineString".equalsIgnoreCase(type)) {
            result.put("coordinates", transformLine(coordinates, calibration));
        } else if ("Polygon".equalsIgnoreCase(type)) {
            List<Object> rings = coordinates instanceof List<?> list ? new ArrayList<>(list) : List.of();
            result.put("coordinates", rings.stream().map(ring -> transformLine(ring, calibration)).toList());
        }
        return result;
    }

    private List<Double> transformCoordinate(Object value, Map<String, Object> calibration) {
        List<?> coordinate = value instanceof List<?> list ? list : List.of(0, 0);
        double x = number(coordinate.size() > 0 ? coordinate.get(0) : 0);
        double y = number(coordinate.size() > 1 ? coordinate.get(1) : 0);
        double scale = number(calibration.getOrDefault("scale", 1));
        double rotation = Math.toRadians(number(calibration.getOrDefault("rotation", 0)));
        double translateX = number(calibration.getOrDefault("translateX", calibration.getOrDefault("translate_x", 0)));
        double translateY = number(calibration.getOrDefault("translateY", calibration.getOrDefault("translate_y", 0)));
        double scaledX = x * scale;
        double scaledY = y * scale;
        double rotatedX = scaledX * Math.cos(rotation) - scaledY * Math.sin(rotation);
        double rotatedY = scaledX * Math.sin(rotation) + scaledY * Math.cos(rotation);
        return List.of(round(rotatedX + translateX), round(rotatedY + translateY));
    }

    private List<List<Double>> transformLine(Object value, Map<String, Object> calibration) {
        List<?> points = value instanceof List<?> list ? list : List.of();
        return points.stream().map(point -> transformCoordinate(point, calibration)).toList();
    }

    private void writeFailures(Long id, List<Map<String, Object>> failures) {
        for (Map<String, Object> failure : failures) {
            recordFailure(id, String.valueOf(failure.getOrDefault("layer", "")), failure, String.valueOf(failure.getOrDefault("message", "转换失败")));
        }
    }

    private void recordFailure(Long jobId, String layerName, Map<String, Object> rawPayload, String message) {
        jdbcTemplate.update(
            "insert into cad_import_failures(job_id, cad_layer_name, entity_handle, entity_type, error_message, raw_payload) values (?, ?, ?, ?, ?, ?)",
            jobId,
            layerName,
            rawPayload.get("handle"),
            rawPayload.get("entityType"),
            message,
            toJson(rawPayload)
        );
    }

    private void validateUpload(MultipartFile file, String targetType, Long targetId) {
        if (file == null || file.isEmpty()) {
            throw badRequest("CAD 文件不能为空");
        }
        if (file.getSize() > cadImportProperties.getMaxFileSizeBytes()) {
            throw badRequest("CAD 文件超过大小限制");
        }
        normalizeTargetType(targetType);
        if (targetId == null || targetId <= 0) {
            throw badRequest("目标园区或楼层不能为空");
        }
        String ext = extension(file.getOriginalFilename());
        if ("dwg".equals(ext) && !cadImportProperties.isEnableDwg()) {
            throw badRequest("当前未启用 DWG 导入，请先转换为 DXF 后上传");
        }
        Set<String> allowed = cadImportProperties.getAllowedExtensions().stream()
            .map(item -> item.toLowerCase(Locale.ROOT).trim())
            .collect(java.util.stream.Collectors.toSet());
        if (!allowed.contains(ext)) {
            throw badRequest("仅支持以下 CAD 文件扩展名：" + String.join(", ", allowed));
        }
    }

    private String normalizeTargetType(String targetType) {
        String value = String.valueOf(targetType == null ? "" : targetType).trim().toUpperCase(Locale.ROOT);
        if (!"CAMPUS".equals(value) && !"FLOOR".equals(value)) {
            throw badRequest("目标类型必须是 CAMPUS 或 FLOOR");
        }
        return value;
    }

    private Map<String, Object> converter(String path, Map<String, Object> request) {
        if (cadImportProperties.isEmbeddedConverter()) {
            Path inputPath = Path.of(String.valueOf(request.get("filePath")));
            if ("/convert/parse".equals(path)) {
                return dxfConverter.parse(inputPath);
            }
            if ("/convert/dxf-to-geojson".equals(path)) {
                return dxfConverter.convert(inputPath, request.get("selectedLayers") instanceof List<?> selected ? selected : List.of());
            }
            throw badRequest("不支持的 CAD 转换动作：" + path);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> response = restOperations.postForObject(cadImportProperties.getConverterUrl() + path, request, Map.class);
        return response == null ? Map.of() : response;
    }

    private Map<String, Object> job(Long id) {
        try {
            return jdbcTemplate.queryForMap("select * from cad_import_jobs where id = ?", id);
        } catch (org.springframework.dao.EmptyResultDataAccessException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 导入任务不存在");
        }
    }

    private List<Map<String, Object>> layers(Long id) {
        return jdbcTemplate.queryForList("select * from cad_import_layers where job_id = ? order by id", id);
    }

    private void updateStatus(Long id, String status, String errorMessage) {
        jdbcTemplate.update(
            "update cad_import_jobs set status = ?, error_message = ?, updated_at = now() where id = ?",
            status,
            errorMessage,
            id
        );
    }

    private String sharedFilePath(Map<String, Object> job) {
        String storageUrl = String.valueOf(job.get("storage_url"));
        String relativePath = storageUrl.startsWith("/uploads/") ? storageUrl.substring("/uploads/".length()) : storageUrl;
        Path root = Path.of(storageProperties.getLocalPath()).toAbsolutePath().normalize();
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw badRequest("CAD 文件路径非法");
        }
        return target.toString();
    }

    private String extension(String fileName) {
        String ext = StringUtils.getFilenameExtension(fileName == null ? "" : fileName);
        return ext == null ? "" : ext.toLowerCase(Locale.ROOT);
    }

    private Map<String, Object> parseFeatureCollection(Object value) {
        Map<String, Object> parsed = parseMap(value);
        return parsed.isEmpty() ? Map.of("type", "FeatureCollection", "features", List.of()) : parsed;
    }

    private Map<String, Object> parseMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, mapValue) -> result.put(String.valueOf(key), mapValue));
            return result;
        }
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(String.valueOf(value), MAP_TYPE);
        } catch (IOException error) {
            return new LinkedHashMap<>();
        }
    }

    private List<Map<String, Object>> mapList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> parseMap(item))
                .toList();
        }
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return List.of();
        }
        try {
            return objectMapper.readValue(String.valueOf(value), MAP_LIST_TYPE);
        } catch (IOException error) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("JSON 序列化失败", error);
        }
    }

    private int intValue(Object value) {
        return (int) number(value);
    }

    private Long longOrNull(Object value) {
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return null;
        }
        return ((Number) (value instanceof Number ? value : Double.parseDouble(String.valueOf(value)))).longValue();
    }

    private double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null || !StringUtils.hasText(String.valueOf(value))) {
            return 0;
        }
        return Double.parseDouble(String.valueOf(value));
    }

    private double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private String safeMessage(RuntimeException error) {
        return error.getMessage() == null ? "CAD 转换失败" : error.getMessage();
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
