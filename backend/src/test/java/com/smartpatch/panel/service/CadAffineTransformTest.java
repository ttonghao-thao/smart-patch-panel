package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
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
}
