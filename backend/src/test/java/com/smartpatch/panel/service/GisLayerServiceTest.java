package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;

class GisLayerServiceTest {

    @Test
    void createLayerRequestsOnlyTheIdGeneratedColumn() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString(), aryEq(new String[] {"id"}))).thenReturn(statement);
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenAnswer(invocation -> {
            PreparedStatementCreator creator = invocation.getArgument(0);
            creator.createPreparedStatement(connection);
            KeyHolder keyHolder = invocation.getArgument(1);
            keyHolder.getKeyList().add(Map.of("id", 12L));
            return 1;
        });
        when(jdbcTemplate.queryForMap("select * from gis_layers where id = ?", 12L)).thenReturn(Map.of(
            "id", 12L,
            "layer_code", "PORTS",
            "layer_name", "端口图层"
        ));
        GisLayerService service = new GisLayerService(jdbcTemplate);

        Map<String, Object> created = service.createLayer(Map.of(
            "layer_code", "PORTS",
            "layer_name", "端口图层"
        ));

        assertEquals(12L, created.get("id"));
        verify(connection).prepareStatement(contains("insert into gis_layers"), aryEq(new String[] {"id"}));
    }

    @Test
    void overviewAddsLegacyFeatureCollections() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GisLayerService service = new GisLayerService(jdbcTemplate);

        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class))).thenReturn(1L);
        when(jdbcTemplate.queryForMap("select * from campuses where id = ?", 1L)).thenReturn(Map.of(
            "id", 1L,
            "name", "总部园区",
            "center_lat", new BigDecimal("31.2304"),
            "center_lng", new BigDecimal("121.4737"),
            "zoom", 17
        ));
        when(jdbcTemplate.queryForList(anyString(), eq(1L))).thenReturn(
            List.of(Map.of(
                "id", 10L,
                "building_code", "B01",
                "building_name", "一号楼",
                "lat", new BigDecimal("31.2305"),
                "lng", new BigDecimal("121.4738"),
                "first_floor_id", 3L
            )),
            List.of(Map.of(
                "id", 20L,
                "code", "D01",
                "name", "管井 1",
                "lat", new BigDecimal("31.2306"),
                "lng", new BigDecimal("121.4739")
            )),
            List.of(Map.of(
                "id", 30L,
                "code", "C01",
                "name", "主干光缆",
                "path_json", "[[31.2304,121.4737],[31.2308,121.4741]]"
            )),
            List.of(),
            List.of(),
            List.of()
        );
        when(jdbcTemplate.queryForList("select * from optical_cables order by id desc")).thenReturn(List.of());

        Map<String, Object> overview = service.overview(null);
        Map<String, Object> features = castMap(overview.get("features"));
        Map<String, Object> buildings = castMap(features.get("legacy-buildings"));
        List<?> buildingFeatures = (List<?>) buildings.get("features");

        assertEquals(1, buildingFeatures.size());
        assertTrue(features.containsKey("legacy-ducts"));
        assertTrue(features.containsKey("legacy-cable-paths"));
    }

    @Test
    void floorOverviewMapsInfoPointYFromTopLeftToOpenLayersCoordinates() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GisLayerService service = new GisLayerService(jdbcTemplate);

        when(jdbcTemplate.queryForList("select * from map_assets where floor_id = ? order by id desc", 5L)).thenReturn(List.of());
        when(jdbcTemplate.queryForList("select * from gis_layers where floor_id = ? order by z_index asc, id asc", 5L)).thenReturn(List.of());
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbcTemplate.queryForList("select * from info_points where floor_id = ? order by id", 5L)).thenReturn(List.of(Map.of(
            "id", 88L,
            "code", "IP-001",
            "name", "工位 1",
            "x_percent", new BigDecimal("25"),
            "y_percent", new BigDecimal("30")
        )));

        Map<String, Object> overview = service.floorOverview(5L);
        Map<String, Object> features = castMap(overview.get("features"));
        Map<String, Object> infoPoints = castMap(features.get("info-points"));
        Map<String, Object> feature = castMap(((List<?>) infoPoints.get("features")).get(0));
        Map<String, Object> geometry = castMap(feature.get("geometry"));

        assertEquals(List.of(25.0, 70.0), geometry.get("coordinates"));
    }

    @Test
    void emptyCampusReturnsEmptyOverviewInsteadOfThrowing() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GisLayerService service = new GisLayerService(jdbcTemplate);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class))).thenThrow(new EmptyResultDataAccessException(1));

        Map<String, Object> overview = service.overview(null);

        assertEquals(List.of(), overview.get("buildings"));
        assertEquals(List.of(), overview.get("layers"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
