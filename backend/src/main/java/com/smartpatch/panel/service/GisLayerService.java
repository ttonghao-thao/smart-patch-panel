package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GisLayerService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public GisLayerService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> overview(Long campusId) {
        Long id = campusId == null ? firstCampusId() : campusId;
        if (id == null) {
            return emptyCampusOverview();
        }
        Map<String, Object> campus = jdbcTemplate.queryForMap("select * from campuses where id = ?", id);
        List<Map<String, Object>> buildings = jdbcTemplate.queryForList(
            """
                select geo.*, b.code as building_code, b.name as building_name,
                       (select min(f.id) from floors f where f.building_id = b.id) as first_floor_id
                from building_geo geo
                join buildings b on b.id = geo.building_id
                where geo.campus_id = ?
                order by geo.id
                """,
            id
        );
        List<Map<String, Object>> ducts = jdbcTemplate.queryForList("select * from ducts where campus_id = ? order by id", id);
        List<Map<String, Object>> cablePaths = jdbcTemplate.queryForList("select * from cable_paths where campus_id = ? order by id", id);
        List<Map<String, Object>> layers = listLayers(id, null);
        Map<String, Object> features = campusFeatureCollections(buildings, ducts, cablePaths, layers);
        return Map.of(
            "campus", campus,
            "buildings", buildings,
            "ducts", ducts,
            "cablePaths", cablePaths,
            "opticalCables", jdbcTemplate.queryForList("select * from optical_cables order by id desc"),
            "layers", layers,
            "features", features,
            "layerStyles", layerStyles(layers)
        );
    }

    public Map<String, Object> floorOverview(Long floorId) {
        List<Map<String, Object>> maps = jdbcTemplate.queryForList("select * from map_assets where floor_id = ? order by id desc", floorId);
        List<Map<String, Object>> infoPoints = jdbcTemplate.queryForList("select * from info_points where floor_id = ? order by id", floorId);
        List<Map<String, Object>> layers = listLayers(null, floorId);
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("info-points", infoPointFeatureCollection(infoPoints));
        appendPersistedFeatureCollections(features, layers);
        return Map.of(
            "floorId", floorId,
            "maps", maps,
            "infoPoints", infoPoints,
            "layers", layers,
            "features", features,
            "layerStyles", layerStyles(layers),
            "projection", Map.of("type", "percent", "extent", List.of(0, 0, 100, 100))
        );
    }

    public List<Map<String, Object>> listLayers(Long campusId, Long floorId) {
        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder("select * from gis_layers where 1 = 1");
        if (campusId != null) {
            sql.append(" and campus_id = ?");
            params.add(campusId);
        }
        if (floorId != null) {
            sql.append(" and floor_id = ?");
            params.add(floorId);
        }
        sql.append(" order by z_index asc, id asc");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    @Transactional
    public Map<String, Object> createLayer(Map<String, Object> payload) {
        Map<String, Object> values = layerValues(payload);
        requireText(values, "layer_code", "图层编码不能为空");
        requireText(values, "layer_name", "图层名称不能为空");
        KeyHolder keyHolder = new GeneratedKeyHolder();
        String columns = String.join(", ", values.keySet());
        String placeholders = String.join(", ", values.keySet().stream().map(key -> "?").toList());
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "insert into gis_layers (" + columns + ") values (" + placeholders + ")",
                new String[] {"id"}
            );
            int index = 1;
            for (Object value : values.values()) {
                statement.setObject(index++, value);
            }
            return statement;
        }, keyHolder);
        Long key = keyHolder.getKeyAs(Long.class);
        if (key == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "图层创建失败");
        }
        return findLayer(key);
    }

    @Transactional
    public Map<String, Object> updateLayer(Long id, Map<String, Object> payload) {
        Map<String, Object> values = layerValues(payload);
        if (values.isEmpty()) {
            return findLayer(id);
        }
        List<Object> params = new ArrayList<>(values.values());
        params.add(id);
        String sets = String.join(", ", values.keySet().stream().map(column -> column + " = ?").toList());
        int updated = jdbcTemplate.update("update gis_layers set " + sets + ", updated_at = now() where id = ?", params.toArray());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图层不存在");
        }
        return findLayer(id);
    }

    @Transactional
    public Map<String, Object> deleteLayer(Long id) {
        int deleted = jdbcTemplate.update("delete from gis_layers where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图层不存在");
        }
        return Map.of("deleted", true, "id", id);
    }

    public Map<String, Object> layerFeatures(Long layerId) {
        ensureLayer(layerId);
        return featureCollection(jdbcTemplate.queryForList("select * from gis_features where layer_id = ? order by id", layerId), true);
    }

    @Transactional
    public Map<String, Object> createFeature(Long layerId, Map<String, Object> payload) {
        ensureLayer(layerId);
        Map<String, Object> values = featureValues(layerId, payload);
        requireText(values, "geometry_json", "几何数据不能为空");
        KeyHolder keyHolder = new GeneratedKeyHolder();
        String columns = String.join(", ", values.keySet());
        String placeholders = String.join(", ", values.keySet().stream().map(key -> "?").toList());
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "insert into gis_features (" + columns + ") values (" + placeholders + ")",
                new String[] {"id"}
            );
            int index = 1;
            for (Object value : values.values()) {
                statement.setObject(index++, value);
            }
            return statement;
        }, keyHolder);
        Long key = keyHolder.getKeyAs(Long.class);
        if (key == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "要素创建失败");
        }
        return findFeature(key);
    }

    @Transactional
    public Map<String, Object> updateFeature(Long id, Map<String, Object> payload) {
        findFeature(id);
        Map<String, Object> values = featureValues(null, payload);
        if (values.isEmpty()) {
            return findFeature(id);
        }
        List<Object> params = new ArrayList<>(values.values());
        params.add(id);
        String sets = String.join(", ", values.keySet().stream().map(column -> column + " = ?").toList());
        int updated = jdbcTemplate.update("update gis_features set " + sets + ", updated_at = now() where id = ?", params.toArray());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "要素不存在");
        }
        return findFeature(id);
    }

    @Transactional
    public Map<String, Object> deleteFeature(Long id) {
        int deleted = jdbcTemplate.update("delete from gis_features where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "要素不存在");
        }
        return Map.of("deleted", true, "id", id);
    }

    private Long firstCampusId() {
        try {
            return jdbcTemplate.queryForObject("select id from campuses order by id limit 1", Long.class);
        } catch (EmptyResultDataAccessException ex) {
            return null;
        }
    }

    private Map<String, Object> emptyCampusOverview() {
        return Map.of(
            "campus", Map.of(),
            "buildings", List.of(),
            "ducts", List.of(),
            "cablePaths", List.of(),
            "opticalCables", List.of(),
            "layers", List.of(),
            "features", Map.of(),
            "layerStyles", Map.of()
        );
    }

    private Map<String, Object> campusFeatureCollections(
        List<Map<String, Object>> buildings,
        List<Map<String, Object>> ducts,
        List<Map<String, Object>> cablePaths,
        List<Map<String, Object>> layers
    ) {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("legacy-buildings", pointFeatureCollection(buildings, "BUILDING", "building_name", "lng", "lat", false));
        features.put("legacy-ducts", pointFeatureCollection(ducts, "DUCT", "name", "lng", "lat", false));
        features.put("legacy-cable-paths", cablePathFeatureCollection(cablePaths));
        appendPersistedFeatureCollections(features, layers);
        return features;
    }

    private Map<String, Object> infoPointFeatureCollection(List<Map<String, Object>> rows) {
        List<Map<String, Object>> features = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Double x = number(row.get("x_percent"));
            Double y = number(row.get("y_percent"));
            if (x == null || y == null) {
                continue;
            }
            features.add(feature(
                row.get("id"),
                "INFO_POINT",
                String.valueOf(row.getOrDefault("code", "")),
                Map.of("type", "Point", "coordinates", List.of(x, 100.0 - y)),
                row
            ));
        }
        return Map.of("type", "FeatureCollection", "features", features);
    }

    private Map<String, Object> pointFeatureCollection(
        List<Map<String, Object>> rows,
        String type,
        String labelColumn,
        String lngColumn,
        String latColumn,
        boolean invertY
    ) {
        List<Map<String, Object>> features = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Double x = number(row.get(lngColumn));
            Double y = number(row.get(latColumn));
            if (x == null || y == null) {
                continue;
            }
            features.add(feature(
                row.get("id"),
                type,
                String.valueOf(row.getOrDefault(labelColumn, row.getOrDefault("code", ""))),
                Map.of("type", "Point", "coordinates", List.of(x, invertY ? 100.0 - y : y)),
                row
            ));
        }
        return Map.of("type", "FeatureCollection", "features", features);
    }

    private Map<String, Object> cablePathFeatureCollection(List<Map<String, Object>> rows) {
        List<Map<String, Object>> features = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object raw = row.get("path_json");
            List<?> latLngPoints = parseList(raw == null ? "[]" : String.valueOf(raw));
            List<List<Double>> coordinates = new ArrayList<>();
            for (Object item : latLngPoints) {
                if (item instanceof List<?> point && point.size() >= 2) {
                    Double lat = number(point.get(0));
                    Double lng = number(point.get(1));
                    if (lat != null && lng != null) {
                        coordinates.add(List.of(lng, lat));
                    }
                }
            }
            if (!coordinates.isEmpty()) {
                features.add(feature(
                    row.get("id"),
                    "CABLE_PATH",
                    String.valueOf(row.getOrDefault("name", row.getOrDefault("code", ""))),
                    Map.of("type", "LineString", "coordinates", coordinates),
                    row
                ));
            }
        }
        return Map.of("type", "FeatureCollection", "features", features);
    }

    private void appendPersistedFeatureCollections(Map<String, Object> target, List<Map<String, Object>> layers) {
        for (Map<String, Object> layer : layers) {
            Object id = layer.get("id");
            if (id == null) {
                continue;
            }
            String key = layerKey(layer);
            target.put(key, featureCollection(jdbcTemplate.queryForList("select * from gis_features where layer_id = ? order by id", id), true));
        }
    }

    private Map<String, Object> featureCollection(List<Map<String, Object>> rows, boolean parseGeometry) {
        List<Map<String, Object>> features = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object geometry = parseGeometry ? parseJsonObject(row.get("geometry_json")) : row.get("geometry_json");
            Object properties = parseJsonObject(row.get("properties_json"));
            if (!(properties instanceof Map<?, ?>)) {
                properties = Map.of();
            }
            Map<String, Object> merged = new LinkedHashMap<>((Map<String, Object>) properties);
            merged.putAll(row);
            features.add(feature(
                row.get("id"),
                String.valueOf(row.getOrDefault("feature_type", "CUSTOM")),
                String.valueOf(row.getOrDefault("feature_name", row.getOrDefault("feature_code", ""))),
                geometry,
                merged
            ));
        }
        return Map.of("type", "FeatureCollection", "features", features);
    }

    private Map<String, Object> feature(Object id, String type, String label, Object geometry, Map<String, Object> properties) {
        return Map.of(
            "type", "Feature",
            "id", id == null ? "" : id,
            "geometry", geometry,
            "properties", new LinkedHashMap<>(properties),
            "featureType", type,
            "label", label
        );
    }

    private Map<String, Object> layerStyles(List<Map<String, Object>> layers) {
        Map<String, Object> styles = new LinkedHashMap<>();
        for (Map<String, Object> layer : layers) {
            styles.put(layerKey(layer), parseJsonObject(layer.get("style_json")));
        }
        return styles;
    }

    private String layerKey(Map<String, Object> layer) {
        Object code = layer.get("layer_code");
        if (code != null && !String.valueOf(code).isBlank()) {
            return String.valueOf(code);
        }
        return "layer-" + layer.get("id");
    }

    private Map<String, Object> findLayer(Long id) {
        try {
            return jdbcTemplate.queryForMap("select * from gis_layers where id = ?", id);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图层不存在");
        }
    }

    private Map<String, Object> findFeature(Long id) {
        try {
            return jdbcTemplate.queryForMap("select * from gis_features where id = ?", id);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "要素不存在");
        }
    }

    private void ensureLayer(Long layerId) {
        findLayer(layerId);
    }

    private Map<String, Object> layerValues(Map<String, Object> payload) {
        Map<String, Object> values = new LinkedHashMap<>();
        copy(payload, values, "campus_id");
        copy(payload, values, "floor_id");
        copy(payload, values, "layer_code");
        copy(payload, values, "layer_name");
        copy(payload, values, "layer_type");
        copy(payload, values, "geometry_type");
        copy(payload, values, "source_type");
        copy(payload, values, "visible");
        copy(payload, values, "editable");
        copy(payload, values, "z_index");
        if (payload.containsKey("style_json")) {
            values.put("style_json", toJson(payload.get("style_json")));
        }
        return values;
    }

    private Map<String, Object> featureValues(Long layerId, Map<String, Object> payload) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (layerId != null) {
            values.put("layer_id", layerId);
        }
        copy(payload, values, "feature_code");
        copy(payload, values, "feature_name");
        copy(payload, values, "feature_type");
        if (payload.containsKey("geometry_json")) {
            values.put("geometry_json", toJson(payload.get("geometry_json")));
        } else if (payload.containsKey("geometry")) {
            values.put("geometry_json", toJson(payload.get("geometry")));
        }
        if (payload.containsKey("properties_json")) {
            values.put("properties_json", toJson(payload.get("properties_json")));
        } else if (payload.containsKey("properties")) {
            values.put("properties_json", toJson(payload.get("properties")));
        }
        copy(payload, values, "source_entity_id");
        copy(payload, values, "source_entity_type");
        return values;
    }

    private void copy(Map<String, Object> from, Map<String, Object> to, String key) {
        if (from.containsKey(key)) {
            to.put(key, from.get(key));
        }
    }

    private void requireText(Map<String, Object> values, String key, String message) {
        Object value = values.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    private Object parseJsonObject(Object value) {
        if (value == null) {
            return Map.of();
        }
        String text = String.valueOf(value);
        if (text.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(text, Object.class);
        } catch (JsonProcessingException ex) {
            return Map.of("raw", text);
        }
    }

    private List<?> parseList(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() {
            });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "JSON 数据格式不正确");
        }
    }

    private Double number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
