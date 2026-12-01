package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CadAffineTransformTest {
    @Test void mapsTranslationScaleAndRotation() {
        var t = new CadAffineTransform(new double[][]{{0,0,80,10},{100,0,80,60},{0,100,30,10}});
        assertArrayEquals(new double[]{70,30}, t.apply(40,20), 1e-8);
    }
    @Test void rejectsCollinearControlPoints() {
        assertThrows(IllegalArgumentException.class, () -> new CadAffineTransform(new double[][]{{0,0,0,0},{10,10,20,10},{20,20,40,20}}));
    }
    @Test void rejectsOutOfBoundsInsteadOfClamping() {
        var t = new CadAffineTransform(new double[][]{{0,0,50,50},{10,0,60,50},{0,10,50,60}});
        assertThrows(IllegalArgumentException.class, () -> t.apply(90,90));
    }
    @Test void rejectsNonFiniteControlPoint() {
        assertThrows(IllegalArgumentException.class, () -> new CadAffineTransform(new double[][]{{0,0,0,0},{10,0,10,0},{0,10,Double.NaN,10}}));
    }

    @Test void preservesRingHolesAcrossMainSheetSwitchAndInverseProjection() {
        var projection = new CadCoordinateProjection();
        projection.register(2, 1, new CadAffineTransform(new double[][]{{0, 0, 10, 10}, {100, 0, 90, 10}, {0, 100, 10, 90}}));
        projection.register(3, 1, new CadAffineTransform(new double[][]{{0, 0, 20, 20}, {100, 0, 80, 20}, {0, 100, 20, 80}}));
        var toThird = projection.between(2, 3);
        assertArrayEquals(new double[]{50, 50}, toThird.apply(new double[]{50, 50}), 1e-8);
        var shape = Map.<String, Object>of("type", "Polygon", "coordinates", List.of(
            List.of(List.of(25, 25), List.of(75, 25), List.of(75, 75), List.of(25, 75), List.of(25, 25)),
            List.of(List.of(45, 45), List.of(55, 45), List.of(55, 55), List.of(45, 55), List.of(45, 45))));
        var mapped = CadCoordinateProjection.geometry(shape, toThird);
        var roundTrip = CadCoordinateProjection.geometry(mapped, projection.between(3, 2));
        assertEquals(2, ((List<?>) mapped.get("coordinates")).size());
        var outer = (List<?>) ((List<?>) roundTrip.get("coordinates")).get(0);
        assertEquals(outer.get(0), outer.get(4));
        assertEquals(25.0, (Double) ((List<?>) outer.get(0)).get(0), 1e-8);
        assertNull(projection.between(2, 4));
    }
}
