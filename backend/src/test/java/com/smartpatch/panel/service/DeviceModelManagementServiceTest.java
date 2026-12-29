package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class DeviceModelManagementServiceTest {

    @Test
    void replacesOnlyRearImageAndKeepsConcurrentWritesVersioned(@TempDir Path directory) throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DevicePortProvisioningService ports = mock(DevicePortProvisioningService.class);
        StorageProperties storage = new StorageProperties();
        storage.setLocalPath(directory.toString());
        DeviceModelManagementService service = new DeviceModelManagementService(
            jdbc, ports, storage);
        when(jdbc.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(Map.of("version", 2, "u_height", 4, "configuration_status", "DRAFT")));
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(80, 12, BufferedImage.TYPE_INT_RGB), "png", buffer);
        MockMultipartFile image = new MockMultipartFile("file", "rear.png", "image/png", buffer.toByteArray());

        assertThatThrownBy(() -> service.replaceRearImage(7L, 1, image))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        MockMultipartFile unreadable = new MockMultipartFile("file", "rear.png", "image/png", new byte[]{1, 2, 3});
        assertThatThrownBy(() -> service.replaceRearImage(7L, 2, unreadable))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(directory.resolve("device-panel-rears")).doesNotExist();

        Map<String, Object> saved = service.replaceRearImage(7L, 2, image);
        String url = (String) saved.get("panel_rear_image_url");
        assertThat(saved).containsEntry("version", 3);
        assertThat(url).startsWith("/uploads/device-panel-rears/").endsWith(".png");
        BufferedImage optimized = ImageIO.read(directory.resolve(url.substring("/uploads/".length())).toFile());
        assertThat(optimized.getWidth()).isEqualTo(3200);
        assertThat(optimized.getHeight()).isEqualTo(1200);
        assertThat(optimized.getRGB(10, 0)).isEqualTo(0xFF000000);
        assertThat(optimized.getRGB(10, 600)).isEqualTo(0xFF000000);
        verify(jdbc).update(contains("set panel_rear_image_url = ?, version = version + 1"), eq(url), eq(7L));
        verify(ports, never()).provisionPortsForModel(7L);
    }

    @Test
    void createsFourUnitDraftModelBeforePortRecognition() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceModelManagementService service = new DeviceModelManagementService(jdbcTemplate, provisioningService, null);
        when(jdbcTemplate.queryForObject("select count(*) from device_brands where id = ?", Long.class, 3L)).thenReturn(1L);
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where lower(model_code) = lower(?)", Long.class, "SW-48"))
            .thenReturn(0L);
        when(jdbcTemplate.queryForObject(contains("insert into device_models"), eq(Long.class),
            eq(3L), eq("SW-48"), eq("SWITCH"), eq(48), eq(4), eq("SWITCH_24_4"), eq(480), eq(""), eq((String) null)))
            .thenReturn(7L);
        when(jdbcTemplate.queryForList(contains("where model.id = ?"), eq(7L)))
            .thenReturn(List.of(Map.of("id", 7L, "configuration_status", "DRAFT", "version", 0)));

        Map<String, Object> created = service.createDraft(Map.of(
            "brand_id", 3L,
            "model_code", "sw-48",
            "device_category", "SWITCH",
            "port_count", 48,
            "u_height", 4
        ));

        assertThat(created).containsEntry("id", 7L).containsEntry("configuration_status", "DRAFT");
        verify(provisioningService, never()).provisionPortsForModel(7L);
    }

    @Test
    void completionUpdatesPresetPortCountFromConfirmedPorts() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceModelManagementService service = new DeviceModelManagementService(jdbcTemplate, provisioningService, null);
        when(jdbcTemplate.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(Map.of("id", 7L, "version", 2, "device_category", "SWITCH", "u_height", 1)));
        when(jdbcTemplate.queryForObject("select count(*) from device_brands where id = ?", Long.class, 3L)).thenReturn(1L);
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where lower(model_code) = lower(?) and id <> ?",
            Long.class, "SW-48", 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForObject("select count(*) from devices where model_id = ?", Long.class, 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForList(
            "select id from device_model_ports where model_id = ? and visual_role = 'PORT'", Long.class, 7L))
            .thenReturn(List.of(11L, 12L));
        when(jdbcTemplate.update(contains("update device_models"),
            eq(3L), eq("SW-48"), eq("SWITCH"), eq("/uploads/device-panels/sw-48-rack-front.png"),
            eq(2), eq(1), eq("SWITCH_24_4"), eq(1000), eq(120), eq(""), eq((String) null), eq(7L), eq(2)))
            .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("where model.id = ?"), eq(7L)))
            .thenReturn(List.of(Map.of(
                "id", 7L,
                "port_count", 2,
                "configuration_status", "READY",
                "version", 3
            )));

        Map<String, Object> payload = Map.of(
            "expectedVersion", 2,
            "brand_id", 3L,
            "model_code", "SW-48",
            "device_category", "SWITCH",
            "panel_image_url", "/uploads/device-panels/sw-48-rack-front.png",
            "port_count", 1,
            "u_height", 1,
            "ports", List.of(port(11L, "GE1", 1), port(12L, "GE2", 2))
        );

        Map<String, Object> saved = service.saveConfiguration(7L, payload);

        assertThat(saved)
            .containsEntry("port_count", 2)
            .containsEntry("configuration_status", "READY");
        verify(provisioningService).provisionPortsForModel(7L);
    }

    @Test
    void completionPreservesModelPortIdentityAndProvisionsInstances() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceModelManagementService service = new DeviceModelManagementService(jdbcTemplate, provisioningService, null);
        when(jdbcTemplate.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(Map.of("id", 7L, "version", 2, "device_category", "SWITCH", "u_height", 1)));
        when(jdbcTemplate.queryForObject("select count(*) from device_brands where id = ?", Long.class, 3L)).thenReturn(1L);
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where lower(model_code) = lower(?) and id <> ?",
            Long.class, "SW-48", 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForObject("select count(*) from devices where model_id = ?", Long.class, 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForList(
            "select id from device_model_ports where model_id = ? and visual_role = 'PORT'", Long.class, 7L))
            .thenReturn(List.of(11L));
        when(jdbcTemplate.update(contains("update device_models"),
            eq(3L), eq("SW-48"), eq("SWITCH"), eq("/uploads/device-panels/sw-48-rack-front.png"),
            eq(1), eq(1), eq("SWITCH_24_4"), eq(1000), eq(120), eq(""), eq((String) null), eq(7L), eq(2)))
            .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("where model.id = ?"), eq(7L)))
            .thenReturn(List.of(Map.of("id", 7L, "configuration_status", "READY", "version", 3)));

        Map<String, Object> saved = service.saveConfiguration(7L, Map.of(
            "expectedVersion", 2,
            "brand_id", 3L,
            "model_code", "SW-48",
            "device_category", "SWITCH",
            "panel_image_url", "/uploads/device-panels/sw-48-rack-front.png",
            "port_count", 1,
            "u_height", 1,
            "standard_width", 1000,
            "standard_height", 120,
            "ports", List.of(port(11L, "GE1", 1))
        ));

        assertThat(saved).containsEntry("configuration_status", "READY").containsEntry("version", 3);
        verify(jdbcTemplate).update(contains("where id = ? and model_id = ?"),
            eq("GE1"), eq("RJ45"), org.mockito.ArgumentMatchers.isNull(), eq(1), eq(1), eq(1),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            eq(1000), eq(120),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            eq(null), eq(null), eq(null), eq(11L), eq(7L));
        verify(provisioningService).provisionPortsForModel(7L);
    }

    @Test
    void deleteRejectsModelUsedByDeviceInstances() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceModelManagementService service = new DeviceModelManagementService(jdbcTemplate, provisioningService, null);
        when(jdbcTemplate.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(Map.of("id", 7L, "system_default", false)));
        when(jdbcTemplate.queryForObject("select count(*) from devices where model_id = ?", Long.class, 7L)).thenReturn(2L);

        assertThatThrownBy(() -> service.delete(7L))
            .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(exception.getReason()).contains("设备实例使用");
            });
    }

    @Test
    void operatorPanelConfigurationKeepsMasterDataAndDeletesOnlyTheExplicitlyRequestedPort() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService provisioningService = mock(DevicePortProvisioningService.class);
        DeviceModelManagementService service = new DeviceModelManagementService(jdbcTemplate, provisioningService, null);
        when(jdbcTemplate.queryForList("select * from device_models where id = ? for update", 7L))
            .thenReturn(List.of(Map.of(
                "id", 7L, "version", 2, "brand_id", 3L, "model_code", "SW-48",
                "device_category", "SWITCH", "u_height", 1, "panel_layout", "SWITCH_24_4", "remark", "")));
        when(jdbcTemplate.queryForObject("select count(*) from device_brands where id = ?", Long.class, 3L)).thenReturn(1L);
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where lower(model_code) = lower(?) and id <> ?",
            Long.class, "SW-48", 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForObject("select count(*) from devices where model_id = ?", Long.class, 7L)).thenReturn(0L);
        when(jdbcTemplate.queryForList(
            "select id from device_model_ports where model_id = ? and visual_role = 'PORT'", Long.class, 7L))
            .thenReturn(List.of(11L, 12L));
        when(jdbcTemplate.queryForObject(contains("from ports port"), eq(Long.class), eq(11L))).thenReturn(0L);
        when(jdbcTemplate.update(contains("update device_models"),
            eq(3L), eq("SW-48"), eq("SWITCH"), eq("/uploads/device-panels/sw-48-rack-front.png"),
            eq(1), eq(1), eq("SWITCH_24_4"), eq(1000), eq(120), eq(""), eq((String) null), eq(7L), eq(2)))
            .thenReturn(1);
        when(jdbcTemplate.queryForList(contains("where model.id = ?"), eq(7L)))
            .thenReturn(List.of(Map.of("id", 7L, "configuration_status", "READY", "version", 3)));

        service.savePanelConfiguration(7L, Map.ofEntries(
            Map.entry("expectedVersion", 2),
            Map.entry("brand_id", 99L),
            Map.entry("model_code", "HACKED"),
            Map.entry("device_category", "DTU"),
            Map.entry("panel_image_url", "/uploads/device-panels/sw-48-rack-front.png"),
            Map.entry("u_height", 2),
            Map.entry("removed_port_ids", List.of(11L)),
            Map.entry("ports", List.of(port(12L, "GE2", 2)))
        ));

        verify(jdbcTemplate).update("delete from device_model_ports where id = ? and model_id = ?", 11L, 7L);
        verify(jdbcTemplate, never()).update("delete from device_model_ports where id = ? and model_id = ?", 12L, 7L);
    }

    private Map<String, Object> port(Long id, String name, int order) {
        return Map.ofEntries(
            Map.entry("id", id),
            Map.entry("port_name", name),
            Map.entry("port_type", "RJ45"),
            Map.entry("port_order", order),
            Map.entry("row_no", 1),
            Map.entry("col_no", order),
            Map.entry("xRatio", 0.1),
            Map.entry("yRatio", 0.2),
            Map.entry("widthRatio", 0.03),
            Map.entry("heightRatio", 0.2),
            Map.entry("originalWidth", 1000),
            Map.entry("originalHeight", 120)
        );
    }
}
