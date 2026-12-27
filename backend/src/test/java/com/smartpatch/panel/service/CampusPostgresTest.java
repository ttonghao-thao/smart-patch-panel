package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.CampusRouting.*;
import com.smartpatch.panel.service.CampusService.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named="CAD_TEST_POSTGRES_URL", matches=".+")
class CampusPostgresTest {
    private static Outline outline(int x) {
        return new Outline("building" + x,List.of(new double[]{x,0},new double[]{x,1},new double[]{x+1,1},new double[]{x+1,0}));
    }

    @Test
    void crossingAndGapsRequireReviewAndDisconnectedSegmentsStaySeparate() {
        var segments = List.of(new Segment(new double[]{1,0},new double[]{10,0},"A"),
            new Segment(new double[]{7,-2},new double[]{7,4},"B"),
            new Segment(new double[]{7,5},new double[]{20,0},"C"));
        assertTrue(new CampusRouting(segments,0).find(outline(0),outline(20),null,null,List.of()).isEmpty());
        var route = new CampusRouting(segments,1).find(outline(0),outline(20),null,null,List.of(1)).get(0);
        assertEquals(1,route.crossings());
        assertEquals(List.of(0,1,2),route.segments());
        assertTrue(route.gap() > .9);
    }

    @Test
    void draftPublishAndRestoreProtectRealBuildingIds() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("CAD_TEST_POSTGRES_URL"),
            System.getenv("CAD_TEST_POSTGRES_USER"), System.getenv("CAD_TEST_POSTGRES_PASSWORD"));
        String schema = "campus_" + UUID.randomUUID().toString().replace("-","");
        JdbcTemplate db = new JdbcTemplate(ds);
        db.execute("create schema " + schema);
        ds.setSchema(schema);
        try {
            Flyway.configure().dataSource(ds).schemas(schema).locations("classpath:db/final-schema").load().migrate();
            db.update("insert into buildings(id,code,name) values (1,'A','A'),(2,'Z','Z')");
            ObjectMapper mapper = new ObjectMapper();
            var service = new CampusService(db,mapper);
            var drawing = mapper.valueToTree(Map.of("outlines",List.of(outline(0),outline(20)),
                "segments", List.of(new Segment(new double[]{1,0},new double[]{20,0},"abc"))));
            long id = service.create("park","park.dxf","key",drawing,"admin");
            var buildings = List.of(new Building(outline(0),1L),new Building(outline(20),2L));
            var q = new Query(0,1,null,null,0,List.of());
            var cable = new Cable("C1",q,List.of(0),Collections.nCopies(12,new Core("UNKNOWN","","","")),true);
            var input = new Input(1,new State(buildings,List.of(),List.of(cable)));
            assertEquals(2,service.write(id,input,false,null,"admin"));
            assertThrows(ResponseStatusException.class,()->service.write(id,input,false,null,"admin"));
            assertThrows(ResponseStatusException.class,()->service.get(id,false));
            assertEquals(1,service.propose(id,2,q).size());
            service.write(id,new Input(2,null),true,null,"admin");
            assertEquals(12,service.get(id,false).state().cables().get(0).cores().size());
            service.replace(id,3,"updated.dxf","updated",drawing,"admin");
            assertFalse(service.get(id,true).state().cables().get(0).reviewed());
            assertFalse(service.get(id,false).paths().get(0).points().isEmpty());
            assertThrows(ResponseStatusException.class,()->service.write(id,new Input(4,null),true,null,"admin"));
            service.write(id,new Input(4,null),false,1L,"admin");
            assertTrue(service.get(id,true).state().cables().isEmpty());
            assertEquals(2,db.queryForObject("select count(*) from campus_building_refs",Integer.class));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->db.update("delete from buildings where id=1"));
            assertThrows(ResponseStatusException.class,()->service.write(id,new Input(5,
                new State(List.of(buildings.get(0),buildings.get(0)),List.of(),List.of())),false,null,"admin"));
        } finally {
            db.execute("drop schema " + schema + " cascade");
        }
    }
}
