package com.smartpatch.panel.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

final class CadCoordinateProjection {
    private record Edge(long target, UnaryOperator<double[]> transform) { }
    private record Step(long sheet, List<Edge> edges) { }

    private final Map<Long, List<Edge>> links = new HashMap<>();

    void register(long source, long target, CadAffineTransform transform) {
        links.computeIfAbsent(source, ignored -> new ArrayList<>()).add(new Edge(target, xy -> transform.project(xy[0], xy[1])));
        links.computeIfAbsent(target, ignored -> new ArrayList<>()).add(new Edge(source, xy -> transform.inverse(xy[0], xy[1])));
    }

    UnaryOperator<double[]> between(long source, long target) {
        if (source == target) return CadAffineTransform::inSheet;
        var queue = new ArrayDeque<Step>();
        var visited = new HashSet<Long>();
        queue.add(new Step(source, List.of()));
        visited.add(source);
        while (!queue.isEmpty()) {
            Step step = queue.removeFirst();
            for (Edge edge : links.getOrDefault(step.sheet(), List.of())) {
                if (!visited.add(edge.target())) continue;
                var path = new ArrayList<>(step.edges());
                path.add(edge);
                if (edge.target() == target) {
                    return xy -> {
                        for (Edge member : path) xy = member.transform().apply(xy);
                        return CadAffineTransform.inSheet(xy);
                    };
                }
                queue.addLast(new Step(edge.target(), path));
            }
        }
        return null;
    }

    static Map<String, Object> geometry(Map<String, Object> shape, UnaryOperator<double[]> projection) {
        if (!(shape.get("coordinates") instanceof List<?> coordinates)) throw new IllegalArgumentException("图形坐标不完整");
        String type = CadRecognitionData.text(shape.get("type"));
        Object result = switch (type) {
            case "LineString" -> path(coordinates, projection);
            case "Polygon" -> coordinates.stream().map(ring -> {
                if (!(ring instanceof List<?> line)) throw new IllegalArgumentException("房间边界不完整");
                return path(line, projection);
            }).toList();
            default -> throw new IllegalArgumentException("无法投影该图形类型");
        };
        return Map.of("type", type, "coordinates", result);
    }

    private static List<List<Double>> path(List<?> vertices, UnaryOperator<double[]> projection) {
        return vertices.stream().map(vertex -> {
            if (!(vertex instanceof List<?> xy) || xy.size() != 2
                || !(xy.get(0) instanceof Number x) || !(xy.get(1) instanceof Number y)) {
                throw new IllegalArgumentException("图形坐标不合法");
            }
            double[] position = projection.apply(new double[]{x.doubleValue(), y.doubleValue()});
            return List.of(position[0], position[1]);
        }).toList();
    }
}
