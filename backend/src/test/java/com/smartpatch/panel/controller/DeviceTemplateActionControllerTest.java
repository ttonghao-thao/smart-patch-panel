package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.rack.DevicePanelTemplateService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.rack.Rj45PortDetector;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.Base64;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

class DeviceTemplateActionControllerTest {

    @TempDir
    Path tempDir;

    @Test
    void cableManagerRejectsLegacyPortGenerationAndWrites() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList("select device_category from device_models where id = ?", String.class, 7L))
            .thenReturn(List.of("CABLE_MANAGER"));
        Rj45PortDetector detector = mock(Rj45PortDetector.class);
        DeviceTemplateActionController controller = new DeviceTemplateActionController(jdbc, mock(DeviceMapper.class),
            new DevicePanelTemplateService(), mock(DevicePortProvisioningService.class), new StorageProperties(), detector);
        assertThrows(ResponseStatusException.class, () -> controller.generatePorts(7L, 24, null));
        assertThrows(ResponseStatusException.class, () -> controller.replacePorts(7L, Map.of("ports", List.of())));
        assertThrows(ResponseStatusException.class, () -> controller.importDetectedPorts(7L, Map.of("ports", List.of())));
        MockMultipartFile image = new MockMultipartFile("file", "cable.png", "image/png",
            Files.readAllBytes(Path.of("../frontend/public/device-panels/default-cable-1u-front.png")));
        assertThrows(ResponseStatusException.class, () -> controller.detectPanelPorts(7L, false, image));
        org.mockito.Mockito.verifyNoInteractions(detector);
        verify(jdbc, never()).update(any(String.class), any(Object[].class));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> samples = (List<Map<String, Object>>) controller.supportedTypes().get("samples");
        assertEquals(1, samples.stream().filter(sample -> "CABLE_MANAGER".equals(sample.get("deviceType"))).count());
        assertTrue(samples.stream().anyMatch(sample -> "CABLE_MANAGER".equals(sample.get("deviceType")) && Integer.valueOf(1).equals(sample.get("uHeight"))));
    }

    @Test
    void uploadPanelImageOptimizesTheThreeHeightsWithoutStretchingOrOverwriting() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(
            "select model_code, device_category, u_height from device_models where id = ?", 7L))
            .thenReturn(List.of(Map.of("model_code", "SW-2U", "device_category", "SWITCH", "u_height", 2)));
        when(jdbcTemplate.queryForList(
            "select model_code, device_category, u_height from device_models where id = ?", 1L))
            .thenReturn(List.of(Map.of("model_code", "SW-1U", "device_category", "SWITCH", "u_height", 1)));
        when(jdbcTemplate.queryForList(
            "select model_code, device_category, u_height from device_models where id = ?", 4L))
            .thenReturn(List.of(Map.of("model_code", "SW-4U", "device_category", "SWITCH", "u_height", 4)));
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        BufferedImage source = new BufferedImage(3200, 590, BufferedImage.TYPE_INT_RGB);
        source.setRGB(100, 100, Color.RED.getRGB());
        source.setRGB(100, 101, Color.RED.getRGB());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(source, "png", output);
        MockMultipartFile file = new MockMultipartFile("file", "sample.png", "image/png", output.toByteArray());

        var result = controller.uploadPanelImage(7L, null, file);

        assertTrue(result.get("url").toString().matches("/uploads/device-panels/switch-sw-2u-2u-[a-f0-9-]+-rack-front\\.png"));
        assertEquals(result.get("url"), result.get("rackFrontImageUrl"));
        Path rackFront = tempDir.resolve("device-panels").resolve(result.get("fileName").toString());
        assertTrue(Files.exists(rackFront));
        BufferedImage rackFrontImage = ImageIO.read(rackFront.toFile());
        assertEquals(3200, rackFrontImage.getWidth());
        assertEquals(600, rackFrontImage.getHeight());
        assertEquals(Color.BLACK.getRGB(), rackFrontImage.getRGB(100, 0));
        assertEquals(Color.RED.getRGB(), rackFrontImage.getRGB(100, 102));
        assertEquals(3200, result.get("width"));
        assertEquals(600, result.get("height"));

        var replacement = controller.uploadPanelImage(7L, null, panelImageFile(4000, 800));
        assertEquals(3200, replacement.get("width"));
        assertEquals(600, replacement.get("height"));
        assertEquals(4000, replacement.get("originalWidth"));
        assertEquals(800, replacement.get("originalHeight"));
        assertFalse(result.get("url").equals(replacement.get("url")));
        assertEquals(Color.RED.getRGB(), ImageIO.read(rackFront.toFile()).getRGB(100, 102));

        var small = controller.uploadPanelImage(1L, null, panelImageFile(120, 40));
        assertEquals(3200, small.get("width"));
        assertEquals(300, small.get("height"));
        assertEquals(120, small.get("originalWidth"));

        var fourUnit = controller.uploadPanelImage(4L, null, panelImageFile(3200, 1200));
        assertEquals(3200, fourUnit.get("width"));
        assertEquals(1200, fourUnit.get("height"));

        var forbidden = assertThrows(ResponseStatusException.class, () ->
            controller.uploadPanelImage(1L, 4, file));
        assertEquals(403, forbidden.getStatusCode().value());
    }

    private MockMultipartFile panelImageFile(int width, int height) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("file", "sample.png", "image/png", output.toByteArray());
    }

    @Test
    void detectPanelPortsCanSaveDetectedCoordinatesToModel() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            provisioningService,
            properties,
            new Rj45PortDetector()
        );
        BufferedImage source = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(300, 300, 52, 46);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(source, "png", output);
        MockMultipartFile file = new MockMultipartFile("file", "panel.png", "image/png", output.toByteArray());

        var result = controller.detectPanelPorts(7L, true, file);

        assertEquals(1, result.get("detected"));
        verify(jdbcTemplate).update("delete from device_model_ports where model_id = ?", 7L);
        ArgumentCaptor<String> insertSql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(
            insertSql.capture(),
            eq(7L),
            eq("1"),
            eq("RJ45"),
            eq(1),
            any(),
            any(),
            eq(1),
            eq(1),
            any(),
            any(),
            eq(2172),
            eq(724),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()
        );
        assertEquals(20, countPlaceholders(insertSql.getValue()));
        verify(jdbcTemplate).update("update device_models set port_count = ?, updated_at = now() where id = ?", 1, 7L);
        verify(provisioningService).provisionPortsForModel(7L);
    }

    @Test
    void detectPanelPortsAcceptsBundledDtuImage() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        MockMultipartFile file = new MockMultipartFile(
            "file",
            "dtu.png",
            "image/png",
            Files.readAllBytes(Path.of("../frontend/public/device-panels/default-dtu-1u-front.png"))
        );

        var result = controller.detectPanelPorts(7L, false, file);

        assertTrue(((Number) result.get("detected")).intValue() >= 3);
    }

    @Test
    void detectStoredPanelPortsReadsUploadedImageWithoutMultipartRoundTrip() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        Path directory = Files.createDirectories(tempDir.resolve("device-panels"));
        BufferedImage source = new BufferedImage(2172, 724, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, 2172, 724);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(300, 300, 52, 46);
        graphics.dispose();
        ImageIO.write(source, "png", directory.resolve("switch-test.png").toFile());

        var result = controller.detectStoredPanelPorts(
            7L,
            false,
            Map.of("imageUrl", "/uploads/device-panels/switch-test.png")
        );

        assertEquals(1, result.get("detected"));
        assertEquals(false, result.get("saved"));
    }

    @Test
    void detectStoredPanelPortsAcceptsInlineBundledImageWithoutMultipartRoundTrip() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        byte[] image = Files.readAllBytes(Path.of("../frontend/public/device-panels/default-panel-1u-24-front.png"));

        var result = controller.detectStoredPanelPorts(
            7L,
            false,
            Map.of(
                "imageUrl", "/device-panels/default-panel-1u-24-front.png",
                "imageData", "data:image/png;base64," + Base64.getEncoder().encodeToString(image)
            )
        );

        assertEquals(25, result.get("detected"));
        assertEquals(true, result.get("calibrated"));
        assertEquals(3200, result.get("imageWidth"));
        assertEquals(300, result.get("imageHeight"));
        assertEquals(false, result.get("saved"));
    }

    @Test
    void detectStoredPanelPortsRejectsUnsupportedInlineImageType() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> controller.detectStoredPanelPorts(
                7L,
                false,
                Map.of("imageUrl", "/device-panels/panel.gif", "imageData", "data:image/gif;base64,R0lGODlh")
            )
        );

        assertEquals(400, error.getStatusCode().value());
        assertTrue(error.getReason().contains("PNG"));
    }

    @Test
    void detectStoredPanelPortsRejectsPathsOutsideUploadDirectory() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> controller.detectStoredPanelPorts(
                7L,
                false,
                Map.of("imageUrl", "/uploads/device-panels/../../application.yml")
            )
        );

        assertEquals(404, error.getStatusCode().value());
    }

    @Test
    void supportedTypesUsesPanelPngForDefaultPatchPanelImage() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            mock(JdbcTemplate.class),
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> types = (List<Map<String, Object>>) controller.supportedTypes().get("types");
        Map<String, Object> patchPanelType = types.stream()
            .filter(type -> "ELECTRONIC_PATCH_PANEL".equals(type.get("value")))
            .findFirst()
            .orElseThrow();

        assertEquals("/device-panels/default-panel-1u-24-front.png", patchPanelType.get("defaultImage"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> samples = (List<Map<String, Object>>) controller.supportedTypes().get("samples");
        var oneUnitSamples = samples.stream().filter(sample -> Integer.valueOf(1).equals(sample.get("uHeight"))).toList();
        assertEquals(4, oneUnitSamples.size());
        for (var sample : oneUnitSamples) {
            assertEquals(3200, sample.get("width"), sample.get("imageUrl").toString());
            assertEquals(300, sample.get("height"), sample.get("imageUrl").toString());
        }
        assertTrue(samples.stream().anyMatch(sample -> "SWITCH".equals(sample.get("deviceType"))
            && Integer.valueOf(2).equals(sample.get("uHeight"))
            && Integer.valueOf(3200).equals(sample.get("width"))
            && Integer.valueOf(600).equals(sample.get("height"))
            && "/device-panels/default-sw-2u-48-front.png".equals(sample.get("imageUrl"))));
    }

    @Test
    void visualEditorRestoresPercentCoordinatesToOriginalPixels() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        when(jdbcTemplate.queryForMap(org.mockito.ArgumentMatchers.any(String.class), eq(7L))).thenReturn(Map.of(
            "id", 7L,
            "model_code", "switch-s",
            "name", "交换机"
        ));
        when(jdbcTemplate.queryForList("select * from device_model_ports where model_id = ? order by row_no, port_order, id", 7L))
            .thenReturn(List.of(Map.of(
                "id", 1L,
                "port_name", "1",
                "x_percent", 50.0,
                "y_percent", 50.0,
                "width_percent", 2.4,
                "height_percent", 6.0
            )));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ports = (List<Map<String, Object>>) controller.visualEditor(7L).get("ports");
        Map<String, Object> port = ports.get(0);

        assertEquals(1086.0, ((Number) port.get("center_x")).doubleValue());
        assertEquals(362.0, ((Number) port.get("center_y")).doubleValue());
        assertEquals(52.13, ((Number) port.get("width")).doubleValue());
        assertEquals(43.44, ((Number) port.get("height")).doubleValue());
    }

    @Test
    void visualEditorPublishesRatioCoordinatesAndRackFrontImageUrlForFrontend() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        when(jdbcTemplate.queryForMap(org.mockito.ArgumentMatchers.any(String.class), eq(7L))).thenReturn(Map.of(
            "id", 7L,
            "model_code", "switch-s",
            "name", "交换机",
            "panel_image_url", "/device-panels/default-sw-1u-24-front.png"
        ));
        when(jdbcTemplate.queryForList("select * from device_model_ports where model_id = ? order by row_no, port_order, id", 7L))
            .thenReturn(List.of(Map.of(
                "id", 1L,
                "port_name", "1",
                "x_ratio", 0.1,
                "y_ratio", 0.2,
                "width_ratio", 0.03,
                "height_ratio", 0.08,
                "original_width", 1200,
                "original_height", 400
            )));

        Map<String, Object> editor = controller.visualEditor(7L);
        @SuppressWarnings("unchecked")
        Map<String, Object> model = (Map<String, Object>) editor.get("model");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ports = (List<Map<String, Object>>) editor.get("ports");
        Map<String, Object> port = ports.get(0);

        assertEquals("/device-panels/default-sw-1u-24-front.png", model.get("originalImageUrl"));
        assertEquals("/device-panels/default-sw-1u-24-front.png", model.get("rackFrontImageUrl"));
        assertEquals(1000, model.get("standard_width"));
        assertEquals(120, model.get("standard_height"));
        assertEquals(0.1, ((Number) port.get("xRatio")).doubleValue(), 0.0001);
        assertEquals(0.2, ((Number) port.get("yRatio")).doubleValue(), 0.0001);
        assertEquals(0.03, ((Number) port.get("widthRatio")).doubleValue(), 0.0001);
        assertEquals(0.08, ((Number) port.get("heightRatio")).doubleValue(), 0.0001);
        assertFalse(port.containsKey("x_percent"));
        assertFalse(port.containsKey("width_percent"));
    }

    @Test
    void replacePortsPreservesExistingTemplatePortIdentityAndCoordinates() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        String[] persistedPortName = new String[1];
        when(jdbcTemplate.update(any(String.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            Object[] args = java.util.Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length);
            if (sql.contains("update device_model_ports")) {
                assertEquals(args.length, countPlaceholders(sql), "update placeholders must match bound arguments");
                persistedPortName[0] = String.valueOf(args[0]);
            }
            return 1;
        });
        when(jdbcTemplate.queryForList("select id from device_model_ports where model_id = ?", Long.class, 7L))
            .thenReturn(List.of(1L));
        when(jdbcTemplate.queryForMap(org.mockito.ArgumentMatchers.any(String.class), eq(7L))).thenReturn(Map.of(
            "id", 7L,
            "model_code", "switch-s",
            "name", "默认交换机",
            "panel_image_url", "/device-panels/default-sw-1u-24-front.png"
        ));
        when(jdbcTemplate.queryForList("select * from device_model_ports where model_id = ? order by row_no, port_order, id", 7L))
            .thenReturn(List.of(Map.of(
                "id", 1L,
                "port_name", "1",
                "x_ratio", 0.15,
                "y_ratio", 0.24,
                "width_ratio", 0.025,
                "height_ratio", 0.15
            )));
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            provisioningService,
            properties,
            new Rj45PortDetector()
        );

        var result = controller.replacePorts(7L, Map.of("ports", List.of(Map.ofEntries(
            Map.entry("id", 1L),
            Map.entry("port_name", "24"),
            Map.entry("port_type", "RJ45"),
            Map.entry("port_order", 1),
            Map.entry("x", 150),
            Map.entry("y", 29),
            Map.entry("width", 25),
            Map.entry("height", 18),
            Map.entry("xRatio", 0.15),
            Map.entry("yRatio", 0.24),
            Map.entry("widthRatio", 0.025),
            Map.entry("heightRatio", 0.15),
            Map.entry("originalWidth", 1000),
            Map.entry("originalHeight", 120)
        ))));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> savedPorts = (List<Map<String, Object>>) result.get("ports");
        assertEquals(1, savedPorts.size());
        assertEquals("24", persistedPortName[0]);
        verify(provisioningService).provisionPortsForModel(7L);
    }

    @Test
    void createTemplateAllowsBlankVendorAndReturnsInsertedTemplate() {
        StorageProperties properties = new StorageProperties();
        properties.setLocalPath(tempDir.toString());
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceTemplateActionController controller = new DeviceTemplateActionController(
            jdbcTemplate,
            mock(DeviceMapper.class),
            new DevicePanelTemplateService(),
            mock(DevicePortProvisioningService.class),
            properties,
            new Rj45PortDetector()
        );
        when(jdbcTemplate.queryForObject(
            contains("insert into device_models"),
            eq(Long.class),
            eq(null),
            eq("custom-switch"),
            eq("SWITCH"),
            eq("/uploads/device-panels/custom.png"),
            eq(24),
            eq(1),
            eq("SWITCH_24_4"),
            eq(1000),
            eq(120),
            eq("")
        )).thenReturn(8L);
        when(jdbcTemplate.queryForMap(org.mockito.ArgumentMatchers.any(String.class), eq(8L))).thenReturn(Map.of(
            "id", 8L,
            "model_code", "custom-switch"
        ));
        when(jdbcTemplate.queryForList("select * from device_model_ports where model_id = ? order by row_no, port_order, id", 8L))
            .thenReturn(List.of());

        @SuppressWarnings("unchecked")
        Map<String, Object> model = (Map<String, Object>) controller.createTemplate(Map.of(
            "model_code", "custom-switch",
            "device_category", "SWITCH",
            "panel_image_url", "/uploads/device-panels/custom.png",
            "port_count", 24,
            "u_height", 1,
            "standard_width", 1200,
            "standard_height", 400,
            "panel_layout", "SWITCH_24_4"
        )).get("model");

        assertEquals(8L, model.get("id"));
        verify(jdbcTemplate, never()).queryForList("select id from device_brands where name = ? order by id limit 1", Long.class, "");
    }

    private long countPlaceholders(String sql) {
        return sql.chars().filter(ch -> ch == '?').count();
    }
}
