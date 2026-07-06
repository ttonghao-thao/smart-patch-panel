package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CadDxfConverterTest {

    @TempDir
    Path tempDir;

    private final CadDxfConverter converter = new CadDxfConverter();

    @Test
    void parsesDxfLayersAndConvertsSelectedLayerToGeoJson() throws Exception {
        Path dxf = tempDir.resolve("floor.dxf");
        Files.writeString(dxf, """
            0
            SECTION
            2
            ENTITIES
            0
            LINE
            8
            弱电桥架
            5
            A1
            10
            0
            20
            0
            11
            10
            21
            0
            0
            POINT
            8
            信息点
            5
            P1
            10
            3
            20
            4
            0
            ENDSEC
            0
            EOF
            """);

        Map<String, Object> parseResult = converter.parse(dxf);
        List<Map<String, Object>> layers = list(parseResult.get("layers"));

        assertEquals(2, layers.size());
        assertTrue(layers.stream().anyMatch(layer -> "弱电桥架".equals(layer.get("name"))));
        assertTrue(layers.stream().anyMatch(layer -> "信息点".equals(layer.get("name"))));

        Map<String, Object> convertResult = converter.convert(dxf, List.of("弱电桥架"));
        List<Map<String, Object>> convertedLayers = list(convertResult.get("layers"));
        Map<String, Object> convertedLayer = convertedLayers.get(0);
        Map<String, Object> collection = map(convertedLayer.get("featureCollection"));
        List<Map<String, Object>> features = list(collection.get("features"));
        Map<String, Object> geometry = map(features.get(0).get("geometry"));

        assertEquals(1, convertedLayers.size());
        assertEquals("弱电桥架", convertedLayer.get("name"));
        assertEquals("LineString", geometry.get("type"));
        assertEquals(List.of(List.of(0.0, 0.0), List.of(10.0, 0.0)), geometry.get("coordinates"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}
