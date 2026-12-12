package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RackVisualizationServiceTest {

    @Test
    void mergesAuthoritativeLinkStateWithoutOverwritingResourceStatus() {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(new java.util.HashMap<>(Map.of("id", 1L, "status", "USED")));

        service.mergeStatuses(ports, List.of(
            new PortStatusView(1L, 9L, 2L, PortLinkState.ERROR, "PANEL_ILLEGAL")
        ));

        assertEquals("USED", ports.get(0).get("status"));
        assertEquals("ERROR", ports.get(0).get("link_state"));
        assertEquals(2L, ports.get(0).get("planned_peer_id"));
        assertEquals(9L, ports.get(0).get("planned_link_id"));
        assertEquals("PANEL_ILLEGAL", ports.get(0).get("verification_reason_code"));
    }

    @Test
    void mapsTemplatePercentGeometryToFixedPanelCoordinates() throws Exception {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(new java.util.HashMap<>(Map.of("id", 1L, "port_id", 1, "port_name", "P01")));
        List<Map<String, Object>> templates = List.of(new java.util.HashMap<>(Map.of(
            "x_percent", 50.0,
            "y_percent", 25.0,
            "width_percent", 10.0,
            "height_percent", 20.0
        )));

        Method method = RackVisualizationService.class.getDeclaredMethod("applyTemplateGeometry", List.class, List.class);
        method.setAccessible(true);
        method.invoke(service, ports, templates);

        assertEquals(2172.0, ((Number) ports.get(0).get("image_width")).doubleValue(), 0.01);
        assertEquals(724.0, ((Number) ports.get(0).get("image_height")).doubleValue(), 0.01);
        assertEquals(1086.0, ((Number) ports.get(0).get("center_x")).doubleValue(), 0.01);
        assertEquals(181.0, ((Number) ports.get(0).get("center_y")).doubleValue(), 0.01);
        assertTrue(((Number) ports.get(0).get("width")).doubleValue() > 200);
        assertTrue(((Number) ports.get(0).get("height")).doubleValue() > 100);
    }

    @Test
    void matchesTemplateGeometryByPortNameBeforeFallingBackToOrder() throws Exception {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(new java.util.HashMap<>(Map.of("id", 1L, "port_id", 2, "port_name", "GE2")));
        ports.add(new java.util.HashMap<>(Map.of("id", 2L, "port_id", 1, "port_name", "GE1")));
        List<Map<String, Object>> templates = List.of(
            new java.util.HashMap<>(Map.of("port_name", "GE1", "x_ratio", 0.10, "y_ratio", 0.20, "width_ratio", 0.03, "height_ratio", 0.10)),
            new java.util.HashMap<>(Map.of("port_name", "GE2", "x_ratio", 0.70, "y_ratio", 0.20, "width_ratio", 0.03, "height_ratio", 0.10))
        );

        Method method = RackVisualizationService.class.getDeclaredMethod("applyTemplateGeometry", List.class, List.class);
        method.setAccessible(true);
        method.invoke(service, ports, templates);

        assertEquals(0.70, ((Number) ports.get(0).get("xRatio")).doubleValue(), 0.0001);
        assertEquals(0.10, ((Number) ports.get(1).get("xRatio")).doubleValue(), 0.0001);
    }

    @Test
    void matchesSwitchGeometryByStableModelPortIdBeforeNameOrRowOrder() throws Exception {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(new java.util.HashMap<>(Map.of("id", 1L, "port_id", 1, "model_port_id", 202L, "port_name", "GE1")));
        List<Map<String, Object>> templates = List.of(
            new java.util.HashMap<>(Map.of("id", 201L, "port_name", "GE1", "x_ratio", 0.10, "y_ratio", 0.20, "width_ratio", 0.03, "height_ratio", 0.10)),
            new java.util.HashMap<>(Map.of("id", 202L, "port_name", "GE2", "x_ratio", 0.70, "y_ratio", 0.20, "width_ratio", 0.03, "height_ratio", 0.10))
        );

        Method method = RackVisualizationService.class.getDeclaredMethod("applyTemplateGeometry", List.class, List.class);
        method.setAccessible(true);
        method.invoke(service, ports, templates);

        assertEquals(0.70, ((Number) ports.get(0).get("xRatio")).doubleValue(), 0.0001);
    }

    @Test
    void publishesRackPortGeometryAsRatioFieldsForFrontend() throws Exception {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        List<Map<String, Object>> ports = new ArrayList<>();
        ports.add(new java.util.HashMap<>(Map.of("id", 1L, "port_id", 1, "port_name", "GE1")));
        List<Map<String, Object>> templates = List.of(new java.util.HashMap<>(Map.of(
            "port_name", "GE1",
            "x_ratio", 0.25,
            "y_ratio", 0.30,
            "width_ratio", 0.04,
            "height_ratio", 0.12,
            "original_width", 1600,
            "original_height", 500
        )));

        Method method = RackVisualizationService.class.getDeclaredMethod("applyTemplateGeometry", List.class, List.class);
        method.setAccessible(true);
        method.invoke(service, ports, templates);

        Map<String, Object> port = ports.get(0);
        assertEquals(0.25, ((Number) port.get("xRatio")).doubleValue(), 0.0001);
        assertEquals(0.30, ((Number) port.get("yRatio")).doubleValue(), 0.0001);
        assertEquals(0.04, ((Number) port.get("widthRatio")).doubleValue(), 0.0001);
        assertEquals(0.12, ((Number) port.get("heightRatio")).doubleValue(), 0.0001);
        assertFalse(port.containsKey("x_percent"));
        assertFalse(port.containsKey("width_percent"));
    }

    @Test
    void usesBundledDefaultPanelImageAsRackFrontImageUrl() throws Exception {
        RackVisualizationService service = new RackVisualizationService(null, null, null);
        Method method = RackVisualizationService.class.getDeclaredMethod("withImageAliases", Map.class);
        method.setAccessible(true);

        @SuppressWarnings("unchecked")
        Map<String, Object> model = (Map<String, Object>) method.invoke(service, Map.of(
            "id", 1L,
            "panel_image_url", "/device-panels/default-panel-1u-24-front.png"
        ));

        assertEquals("/device-panels/default-panel-1u-24-front.png", model.get("originalImageUrl"));
        assertEquals("/device-panels/default-panel-1u-24-front.png", model.get("rackFrontImageUrl"));
    }
}
