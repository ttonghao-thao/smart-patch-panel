package com.smartpatch.panel.service;

import static com.smartpatch.panel.service.CadRecognitionData.bad;
import static com.smartpatch.panel.service.CadRecognitionData.text;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Percent coordinates refer to the full drawing, never the zoomed viewport. */
record DrawingScale(double width, double height, String originalUnit, boolean model, boolean raster) {
    private static final Map<String, Double> UNITS = Map.of(
        "MILLIMETER", .001, "CENTIMETER", .01, "METER", 1., "INCH", .0254, "FOOT", .3048);

    static DrawingScale of(Map<String, Object> bounds, Object unit, Object layout, boolean raster) {
        return new DrawingScale(value(bounds.get("maxX")) - value(bounds.get("minX")),
            value(bounds.get("maxY")) - value(bounds.get("minY")),
            text(unit).isBlank() ? "UNITLESS" : text(unit), "Model".equalsIgnoreCase(text(layout)), raster);
    }

    private static double value(Object raw) {
        return raw instanceof Number n ? n.doubleValue() : Double.NaN;
    }

    private static boolean positive(double n) {
        return Double.isFinite(n) && n > 0;
    }

    private static double percent(Object input) {
        double n = value(input);
        if (!(n >= 0 && n <= 100)) throw bad("请在图纸内选择两个参考点");
        return n;
    }

    Map<String, Object> calibrate(Map<String, Object> request, String operator) {
        String method = text(request.getOrDefault("method", "TWO_POINT"));
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("method", method);
        saved.put("reviewedBy", operator);
        saved.put("reviewedAt", Instant.now().toString());
        if ("AUTO".equals(method)) return saved;
        double w = width, h = height;
        if (raster) {
            w = value(request.get("imageWidth"));
            h = value(request.get("imageHeight"));
            saved.put("imageWidth", w);
            saved.put("imageHeight", h);
        }
        if (!positive(w) || !positive(h)) throw bad("缺少有效的图纸范围，请检查底图");
        double factor;
        if ("UNIT".equals(method) && !raster) {
            String unit = text(request.get("unit"));
            if (!UNITS.containsKey(unit)) throw bad("请选择支持的绘图单位");
            saved.put("unit", unit);
            factor = UNITS.get(unit);
        } else if ("TWO_POINT".equals(method)) {
            double x1 = percent(request.get("x1")), y1 = percent(request.get("y1"));
            double x2 = percent(request.get("x2")), y2 = percent(request.get("y2"));
            double distance = Math.hypot((x2 - x1) * w / 100, (y2 - y1) * h / 100);
            double meters = value(request.get("knownMeters"));
            if (!positive(distance) || !positive(meters) || meters >= 1_000_000) throw bad("请选取不同的两点并填写有效长度");
            saved.putAll(Map.of("x1", x1, "y1", y1, "x2", x2, "y2", y2,
                "knownMeters", meters, "drawingUnits", distance));
            factor = meters / distance;
        } else throw bad("当前底图不支持此校准方式");
        if (!positive(factor) || !positive(w * factor) || !positive(h * factor)) throw bad("换算比例无效");
        saved.put("metersPerDrawingUnit", factor);
        return saved;
    }

    Map<String, Object> describe(Object calibration) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("originalUnit", originalUnit);
        result.put("raster", raster);
        result.put("canUseUnits", !raster && positive(width) && positive(height));
        Map<?, ?> saved = calibration instanceof Map<?, ?> map ? map : Map.of();
        String method = text(saved.get("method"));
        if (method.isBlank()) method = saved.containsKey("metersPerDrawingUnit") ? "TWO_POINT" : "AUTO";
        boolean auto = "AUTO".equals(method);
        double factor = auto && model && !raster ? UNITS.getOrDefault(originalUnit, 0.) : value(saved.get("metersPerDrawingUnit"));
        double w = raster ? value(saved.get("imageWidth")) : width;
        double h = raster ? value(saved.get("imageHeight")) : height;
        result.put("method", method);
        result.put("unit", auto ? originalUnit : text(saved.get("unit")));
        result.put("calibration", saved);
        if (positive(factor) && positive(w * factor) && positive(h * factor)) {
            result.put("widthMeters", w * factor);
            result.put("heightMeters", h * factor);
            result.put("metersPerDrawingUnit", factor);
        }
        return result;
    }
}
