package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.StoredFile;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.client.RestOperations;
import org.springframework.web.server.ResponseStatusException;

class CadImportServiceTest {

    @Test
    void uploadRejectsDwgWhenDwgIsDisabled() throws Exception {
        CadImportService service = serviceWithMocks(mock(JdbcTemplate.class), mock(StorageService.class), mock(RestOperations.class));
        MockMultipartFile file = new MockMultipartFile("file", "floor.dwg", "application/octet-stream", "dwg".getBytes());

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> service.upload(file, "FLOOR", 2L, "admin")
        );

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @Test
    void convertSelectedDxfLayerWritesGisLayerAndFeatures() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        StorageService storageService = mock(StorageService.class);
        RestOperations restOperations = mock(RestOperations.class);
        CadImportService service = serviceWithMocks(jdbcTemplate, storageService, restOperations);

        Map<String, Object> readyJob = Map.of(
            "id", 9L,
            "job_no", "CAD-001",
            "file_name", "floor.dxf",
            "file_type", "DXF",
            "storage_url", "/uploads/cad/floor.dxf",
            "target_type", "FLOOR",
            "target_id", 5L,
            "calibration_json", "{\"scale\":2,\"translateX\":10,\"translateY\":20}",
            "status", "READY_FOR_MAPPING"
        );
        Map<String, Object> successJob = Map.of(
            "id", 9L,
            "job_no", "CAD-001",
            "file_name", "floor.dxf",
            "file_type", "DXF",
            "storage_url", "/uploads/cad/floor.dxf",
            "target_type", "FLOOR",
            "target_id", 5L,
            "calibration_json", "{\"scale\":2,\"translateX\":10,\"translateY\":20}",
            "status", "SUCCESS"
        );
        when(jdbcTemplate.queryForMap("select * from cad_import_jobs where id = ?", 9L)).thenReturn(readyJob, successJob);
        when(jdbcTemplate.queryForList("select * from cad_import_layers where job_id = ? order by id", 9L)).thenReturn(List.of(Map.of(
            "id", 3L,
            "job_id", 9L,
            "cad_layer_name", "弱电桥架",
            "selected", true
        )));
        when(jdbcTemplate.queryForObject(contains("insert into gis_layers"), eq(Long.class), isNull(), eq(5L), anyString(), eq("弱电桥架"), anyString())).thenReturn(77L);
        when(restOperations.postForObject(anyString(), any(), eq(Map.class))).thenReturn(Map.of(
            "layers", List.of(Map.of(
                "name", "弱电桥架",
                "entityCount", 1,
                "featureCollection", Map.of(
                    "type", "FeatureCollection",
                    "features", List.of(Map.of(
                        "type", "Feature",
                        "geometry", Map.of("type", "LineString", "coordinates", List.of(List.of(0, 0), List.of(10, 0))),
                        "properties", Map.of("entityType", "LINE", "handle", "A1")
                    ))
                )
            )),
            "failures", List.of()
        ));

        Map<String, Object> result = service.convert(9L);

        assertEquals("SUCCESS", result.get("status"));
        verify(jdbcTemplate).update(eq("update cad_import_layers set selected = true, target_gis_layer_id = ? where job_id = ? and cad_layer_name = ?"), eq(77L), eq(9L), eq("弱电桥架"));
        ArgumentCaptor<String> geometryCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(contains("insert into gis_features"), any(), eq("弱电桥架-1"), eq("弱电桥架"), eq("LINE"), geometryCaptor.capture(), any(), any(), any());
        assertEquals(
            Map.of("type", "LineString", "coordinates", List.of(List.of(10.0, 20.0), List.of(30.0, 20.0))),
            new ObjectMapper().readValue(geometryCaptor.getValue(), Map.class)
        );
    }

    private CadImportService serviceWithMocks(JdbcTemplate jdbcTemplate, StorageService storageService, RestOperations restOperations) throws Exception {
        CadImportProperties properties = new CadImportProperties();
        properties.setConverterUrl("http://converter:8090");
        StorageProperties storageProperties = new StorageProperties();
        storageProperties.setLocalPath("/app/uploads");
        when(storageService.store(any(), eq("cad"))).thenReturn(new StoredFile("floor.dxf", "/uploads/cad/floor.dxf", "application/dxf", 12));
        return new CadImportService(jdbcTemplate, storageService, restOperations, new CadDxfConverter(), new ObjectMapper(), properties, storageProperties);
    }
}
