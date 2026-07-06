package com.smartpatch.panel.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class CadDxfConverter {

    public Map<String, Object> parse(Path inputPath) {
        ConversionResult result = parseDxf(inputPath, null);
        return Map.of("layers", summarizeLayers(result.layers()), "failures", result.failures());
    }

    public Map<String, Object> convert(Path inputPath, Collection<?> selectedLayers) {
        Set<String> selected = selectedLayers == null
            ? Set.of()
            : selectedLayers.stream().map(String::valueOf).filter(item -> !item.isBlank()).collect(Collectors.toSet());
        ConversionResult result = parseDxf(inputPath, selected.isEmpty() ? null : selected);
        return Map.of("layers", result.layers(), "failures", result.failures());
    }

    private ConversionResult parseDxf(Path inputPath, Set<String> selectedLayers) {
        List<Group> groups = readGroups(inputPath);
        Map<String, Map<String, Object>> layers = new LinkedHashMap<>();
        List<Map<String, Object>> failures = new ArrayList<>();
        int index = 0;
        while (index < groups.size()) {
            Group group = groups.get(index);
            FeatureResult result;
            if ("POLYLINE".equals(group.type())) {
                List<List<Pair>> vertices = new ArrayList<>();
                List<Pair> startPairs = group.pairs();
                index++;
                while (index < groups.size() && !"SEQEND".equals(groups.get(index).type())) {
                    if ("VERTEX".equals(groups.get(index).type())) {
                        vertices.add(groups.get(index).pairs());
                    }
                    index++;
                }
                result = polylineFeature(startPairs, vertices);
            } else {
                result = entityFeature(group.type(), group.pairs());
            }

            if (result.feature() != null) {
                Map<String, Object> properties = map(result.feature().get("properties"));
                String layerName = String.valueOf(properties.getOrDefault("layer", "0"));
                if (selectedLayers == null || selectedLayers.contains(layerName)) {
                    addFeature(layers, layerName, result.feature());
                }
            }
            if (result.failure() != null) {
                String layerName = String.valueOf(result.failure().getOrDefault("layer", ""));
                if (selectedLayers == null || selectedLayers.contains(layerName)) {
                    failures.add(result.failure());
                }
            }
            index++;
        }
        return new ConversionResult(new ArrayList<>(layers.values()), failures);
    }

    private List<Group> readGroups(Path inputPath) {
        try {
            String content = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(Files.readAllBytes(inputPath))).toString();
            String[] lines = content.split("\\R", -1);
            List<Pair> pairs = new ArrayList<>();
            for (int index = 0; index + 1 < lines.length; index += 2) {
                pairs.add(new Pair(lines[index].trim(), lines[index + 1].trim()));
            }

            List<Group> groups = new ArrayList<>();
            String currentType = null;
            List<Pair> currentPairs = new ArrayList<>();
            for (Pair pair : pairs) {
                if ("0".equals(pair.code())) {
                    if (currentType != null) {
                        groups.add(new Group(currentType, currentPairs));
                    }
                    currentType = pair.value().toUpperCase(Locale.ROOT);
                    currentPairs = new ArrayList<>();
                } else {
                    currentPairs.add(pair);
                }
            }
            if (currentType != null) {
                groups.add(new Group(currentType, currentPairs));
            }
            return groups;
        } catch (IOException error) {
            throw new IllegalArgumentException("DXF 文件读取失败：" + error.getMessage(), error);
        }
    }

    private FeatureResult entityFeature(String entityType, List<Pair> pairs) {
        String layer = firstValue(pairs, "8", "0");
        String handle = firstValue(pairs, "5", null);
        try {
            return switch (entityType) {
                case "LINE" -> new FeatureResult(
                    feature("LineString", List.of(
                        List.of(firstDouble(pairs, "10"), firstDouble(pairs, "20")),
                        List.of(firstDouble(pairs, "11"), firstDouble(pairs, "21"))
                    ), layer, entityType, handle, null),
                    null
                );
                case "POINT" -> new FeatureResult(
                    feature("Point", List.of(firstDouble(pairs, "10"), firstDouble(pairs, "20")), layer, entityType, handle, null),
                    null
                );
                case "LWPOLYLINE" -> polylineFromCoordinates(entityType, layer, handle, pairedCoordinates(pairs), intValue(firstValue(pairs, "70", "0")));
                case "CIRCLE" -> new FeatureResult(
                    feature("Polygon", List.of(circlePoints(
                        List.of(firstDouble(pairs, "10"), firstDouble(pairs, "20")),
                        firstDouble(pairs, "40"),
                        0,
                        360,
                        true
                    )), layer, entityType, handle, null),
                    null
                );
                case "ARC" -> new FeatureResult(
                    feature("LineString", circlePoints(
                        List.of(firstDouble(pairs, "10"), firstDouble(pairs, "20")),
                        firstDouble(pairs, "40"),
                        firstDouble(pairs, "50"),
                        firstDouble(pairs, "51"),
                        false
                    ), layer, entityType, handle, null),
                    null
                );
                case "TEXT", "MTEXT" -> {
                    Map<String, Object> extra = new LinkedHashMap<>();
                    extra.put("label", firstValue(pairs, "1", firstValue(pairs, "3", "")));
                    extra.put("text", firstValue(pairs, "1", ""));
                    yield new FeatureResult(
                        feature("Point", List.of(firstDouble(pairs, "10"), firstDouble(pairs, "20")), layer, entityType, handle, extra),
                        null
                    );
                }
                case "SECTION", "ENDSEC", "EOF", "TABLE", "ENDTAB", "BLOCK", "ENDBLK", "SEQEND", "VERTEX" -> new FeatureResult(null, null);
                default -> new FeatureResult(null, failure(layer, handle, entityType, "Unsupported DXF entity", pairs));
            };
        } catch (RuntimeException error) {
            return new FeatureResult(null, failure(layer, handle, entityType, error.getMessage(), pairs));
        }
    }

    private FeatureResult polylineFeature(List<Pair> polylinePairs, List<List<Pair>> vertexGroups) {
        String layer = firstValue(polylinePairs, "8", "0");
        String handle = firstValue(polylinePairs, "5", null);
        try {
            List<List<Double>> coordinates = vertexGroups.stream()
                .map(vertex -> List.of(firstDouble(vertex, "10"), firstDouble(vertex, "20")))
                .collect(Collectors.toCollection(ArrayList::new));
            return polylineFromCoordinates("POLYLINE", layer, handle, coordinates, intValue(firstValue(polylinePairs, "70", "0")));
        } catch (RuntimeException error) {
            return new FeatureResult(null, failure(layer, handle, "POLYLINE", error.getMessage(), polylinePairs));
        }
    }

    private FeatureResult polylineFromCoordinates(String entityType, String layer, String handle, List<List<Double>> coordinates, int flags) {
        if (coordinates.size() < 2) {
            throw new IllegalArgumentException(entityType + " requires at least two vertices");
        }
        boolean closed = (flags & 1) == 1;
        List<List<Double>> normalized = new ArrayList<>(coordinates);
        if (closed && !normalized.get(0).equals(normalized.get(normalized.size() - 1))) {
            normalized.add(normalized.get(0));
        }
        String geometryType = closed && normalized.size() >= 4 ? "Polygon" : "LineString";
        Object geometryCoordinates = "Polygon".equals(geometryType) ? List.of(normalized) : normalized;
        return new FeatureResult(feature(geometryType, geometryCoordinates, layer, entityType, handle, null), null);
    }

    private List<List<Double>> pairedCoordinates(List<Pair> pairs) {
        List<Double> xs = pairs.stream().filter(pair -> "10".equals(pair.code())).map(pair -> Double.parseDouble(pair.value())).toList();
        List<Double> ys = pairs.stream().filter(pair -> "20".equals(pair.code())).map(pair -> Double.parseDouble(pair.value())).toList();
        int size = Math.min(xs.size(), ys.size());
        List<List<Double>> coordinates = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            coordinates.add(List.of(xs.get(index), ys.get(index)));
        }
        return coordinates;
    }

    private Map<String, Object> feature(String geometryType, Object coordinates, String layer, String entityType, String handle, Map<String, Object> extraProps) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("layer", layer);
        properties.put("entityType", entityType);
        properties.put("handle", handle);
        if (extraProps != null) {
            properties.putAll(extraProps);
        }
        Map<String, Object> geometry = new LinkedHashMap<>();
        geometry.put("type", geometryType);
        geometry.put("coordinates", coordinates);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "Feature");
        item.put("geometry", geometry);
        item.put("properties", properties);
        return item;
    }

    private Map<String, Object> failure(String layer, String handle, String entityType, String message, List<Pair> pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("layer", layer);
        result.put("handle", handle);
        result.put("entityType", entityType);
        result.put("message", message == null ? "转换失败" : message);
        result.put("raw", pairs.stream().limit(20).map(pair -> List.of(pair.code(), pair.value())).toList());
        return result;
    }

    private void addFeature(Map<String, Map<String, Object>> layers, String layerName, Map<String, Object> item) {
        Map<String, Object> layer = layers.computeIfAbsent(layerName, ignored -> {
            Map<String, Object> created = new LinkedHashMap<>();
            created.put("name", layerName);
            created.put("entityCount", 0);
            created.put("entityTypes", new LinkedHashMap<String, Integer>());
            created.put("bounds", null);
            created.put("featureCollection", featureCollection());
            return created;
        });
        layer.put("entityCount", ((Number) layer.get("entityCount")).intValue() + 1);
        Map<String, Integer> entityTypes = castEntityTypes(layer.get("entityTypes"));
        Map<String, Object> properties = map(item.get("properties"));
        String entityType = String.valueOf(properties.getOrDefault("entityType", "UNKNOWN"));
        entityTypes.put(entityType, entityTypes.getOrDefault(entityType, 0) + 1);
        Map<String, Object> featureCollection = map(layer.get("featureCollection"));
        List<Map<String, Object>> features = castFeatureList(featureCollection.get("features"));
        features.add(item);
        layer.put("bounds", mergeBounds(castBounds(layer.get("bounds")), geometryBounds(map(item.get("geometry")))));
    }

    private Map<String, Object> featureCollection() {
        Map<String, Object> collection = new LinkedHashMap<>();
        collection.put("type", "FeatureCollection");
        collection.put("features", new ArrayList<Map<String, Object>>());
        return collection;
    }

    private List<Map<String, Object>> summarizeLayers(List<Map<String, Object>> layers) {
        return layers.stream().map(layer -> {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("name", layer.get("name"));
            summary.put("entityCount", layer.get("entityCount"));
            summary.put("entityTypes", layer.get("entityTypes"));
            summary.put("bounds", layer.get("bounds"));
            return summary;
        }).toList();
    }

    private List<Double> geometryBounds(Map<String, Object> geometry) {
        List<List<Double>> coordinates = flattenCoordinates(geometry.get("coordinates"));
        if (coordinates.isEmpty()) {
            return null;
        }
        double minX = coordinates.stream().mapToDouble(point -> point.get(0)).min().orElse(0);
        double minY = coordinates.stream().mapToDouble(point -> point.get(1)).min().orElse(0);
        double maxX = coordinates.stream().mapToDouble(point -> point.get(0)).max().orElse(0);
        double maxY = coordinates.stream().mapToDouble(point -> point.get(1)).max().orElse(0);
        return List.of(minX, minY, maxX, maxY);
    }

    private List<List<Double>> flattenCoordinates(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        if (list.size() >= 2 && list.get(0) instanceof Number && list.get(1) instanceof Number) {
            return List.of(List.of(((Number) list.get(0)).doubleValue(), ((Number) list.get(1)).doubleValue()));
        }
        List<List<Double>> result = new ArrayList<>();
        for (Object item : list) {
            result.addAll(flattenCoordinates(item));
        }
        return result;
    }

    private List<Double> mergeBounds(List<Double> current, List<Double> next) {
        if (current == null) {
            return next;
        }
        if (next == null) {
            return current;
        }
        return List.of(
            Math.min(current.get(0), next.get(0)),
            Math.min(current.get(1), next.get(1)),
            Math.max(current.get(2), next.get(2)),
            Math.max(current.get(3), next.get(3))
        );
    }

    private List<List<Double>> circlePoints(List<Double> center, double radius, double start, double end, boolean close) {
        if (end < start) {
            end += 360;
        }
        int steps = Math.max(8, (int) (Math.abs(end - start) / 12));
        List<List<Double>> coordinates = new ArrayList<>();
        for (int index = 0; index <= steps; index++) {
            double angle = Math.toRadians(start + (end - start) * index / steps);
            coordinates.add(List.of(
                round(center.get(0) + Math.cos(angle) * radius),
                round(center.get(1) + Math.sin(angle) * radius)
            ));
        }
        if (close && !coordinates.get(0).equals(coordinates.get(coordinates.size() - 1))) {
            coordinates.add(coordinates.get(0));
        }
        return coordinates;
    }

    private String firstValue(List<Pair> pairs, String code, String fallback) {
        return pairs.stream().filter(pair -> code.equals(pair.code())).map(Pair::value).findFirst().orElse(fallback);
    }

    private double firstDouble(List<Pair> pairs, String code) {
        String value = firstValue(pairs, code, null);
        if (value == null) {
            throw new IllegalArgumentException("Missing group code " + code);
        }
        return Double.parseDouble(value);
    }

    private int intValue(String value) {
        return value == null || value.isBlank() ? 0 : Integer.parseInt(value);
    }

    private double round(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> source ? (Map<String, Object>) source : new HashMap<>();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Integer> castEntityTypes(Object value) {
        return value instanceof Map<?, ?> source ? (Map<String, Integer>) source : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> castFeatureList(Object value) {
        return value instanceof List<?> source ? (List<Map<String, Object>>) source : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private List<Double> castBounds(Object value) {
        return value instanceof List<?> source ? (List<Double>) source : null;
    }

    private record Pair(String code, String value) {
    }

    private record Group(String type, List<Pair> pairs) {
    }

    private record FeatureResult(Map<String, Object> feature, Map<String, Object> failure) {
    }

    private record ConversionResult(List<Map<String, Object>> layers, List<Map<String, Object>> failures) {
    }
}
