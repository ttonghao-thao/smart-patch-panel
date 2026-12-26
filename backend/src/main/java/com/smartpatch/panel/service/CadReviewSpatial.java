package com.smartpatch.panel.service;

import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Validated, projected polygons only. Edge contact (including hole edges) never proves ownership. */
final class CadReviewSpatial {
    private final Path2D.Double area = new Path2D.Double(Path2D.WIND_EVEN_ODD);
    private final List<Line2D.Double> edges = new ArrayList<>();
    final long sheet;

    CadReviewSpatial(long sheet, Map<?, ?> geometry) {
        this.sheet = sheet;
        for (Object ring : (List<?>) geometry.get("coordinates")) {
            boolean first = true;
            double lastX = 0, lastY = 0;
            for (Object point : (List<?>) ring) {
                List<?> pair = (List<?>) point;
                double x = ((Number) pair.get(0)).doubleValue(), y = ((Number) pair.get(1)).doubleValue();
                if (first) area.moveTo(x, y);
                else {
                    area.lineTo(x, y);
                    edges.add(new Line2D.Double(lastX, lastY, x, y));
                }
                first = false;
                lastX = x;
                lastY = y;
            }
            area.closePath();
        }
    }

    enum Location { OUTSIDE, INSIDE, EDGE }

    Location locate(double x, double y) {
        // CAD percentage coordinates are persisted at finite precision.
        double epsilon = 0.0001;
        if (!area.getBounds2D().intersects(x - epsilon, y - epsilon, 2 * epsilon, 2 * epsilon)) return Location.OUTSIDE;
        for (var edge : edges) if (edge.ptSegDist(x, y) <= epsilon) return Location.EDGE;
        return area.contains(x, y) ? Location.INSIDE : Location.OUTSIDE;
    }
}
