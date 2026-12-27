package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class DrawingScaleTest {
    private final Map<String, Object> bounds = Map.of("minX", -100, "maxX", 2900, "minY", 50, "maxY", 4050);

    @Test void declaredUnitsOnlyApplyToModelSpace() {
        for (var entry : Map.of("MILLIMETER", 3., "CENTIMETER", 30., "METER", 3000., "INCH", 76.2, "FOOT", 914.4).entrySet()) {
            var scale = DrawingScale.of(bounds, entry.getKey(), "Model", false);
            assertEquals(entry.getValue(), (double) scale.describe(null).get("widthMeters"), 1e-8);
        }
        assertFalse(DrawingScale.of(bounds, "METER", "Layout1", false).describe(null).containsKey("widthMeters"));
        assertFalse(DrawingScale.of(bounds, "UNITLESS", "Model", false).describe(null).containsKey("widthMeters"));
    }

    @Test void calibrationUsesBothAxesAndHandlesLegacyRecords() {
        var scale = DrawingScale.of(bounds, "UNITLESS", "Model", false);
        var saved = scale.calibrate(Map.of("x1", 0, "y1", 0, "x2", 100, "y2", 100, "knownMeters", 10), "qa");
        assertEquals(6., scale.describe(saved).get("widthMeters"));
        assertEquals(8., scale.describe(Map.of("metersPerDrawingUnit", .002)).get("heightMeters"));
        assertFalse(scale.describe(scale.calibrate(Map.of("method", "AUTO"), "qa")).containsKey("widthMeters"));
    }

    @Test void rejectsDegenerateAndNonFiniteValues() {
        var scale = DrawingScale.of(bounds, "MILLIMETER", "Model", false);
        for (double end : new double[]{0, -1, 101, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(ResponseStatusException.class, () -> scale.calibrate(Map.of("x1", 0, "y1", 0, "x2", end, "y2", 0, "knownMeters", 8), "qa"));
        }
        assertThrows(ResponseStatusException.class, () -> scale.calibrate(Map.of("method", "UNIT", "unit", "UNKNOWN"), "qa"));
        assertThrows(ResponseStatusException.class, () -> scale.calibrate(Map.of("x1", 0, "y1", 0, "x2", 1, "y2", 0, "knownMeters", -1), "qa"));
    }
}
