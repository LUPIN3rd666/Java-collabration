package com.trading.ui.chart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Coordinate mapping is pure math and must be covered without a JavaFX toolkit.
 */
class ChartGeometryTest {

    private static ChartGeometry geometry() {
        return new ChartGeometry(800, 400, 50, 20, 20, 40,
                1, 100, 90.0, 110.0);
    }

    @Test
    @DisplayName("tick-to-x mapping uses the padded plot area")
    void xMapping() {
        ChartGeometry geometry = geometry();

        assertEquals(50.0, geometry.xForTick(1), 1e-9);
        assertEquals(50.0 + geometry.plotWidth(), geometry.xForTick(100), 1e-9);
        assertEquals(50.0 + (49.0 / 99.0) * geometry.plotWidth(),
                geometry.xForTick(50), 1e-9);
    }

    @Test
    @DisplayName("value-to-y mapping is inverted and padded")
    void yMapping() {
        ChartGeometry geometry = geometry();

        assertEquals(20.0, geometry.yForValue(110.0), 1e-9);
        assertEquals(20.0 + geometry.plotHeight(), geometry.yForValue(90.0), 1e-9);
    }

    @Test
    @DisplayName("tickAtX and valueAtY invert the mapping")
    void inverseMapping() {
        ChartGeometry geometry = geometry();

        int tick = geometry.tickAtX(geometry.xForTick(37));
        assertEquals(37, tick);
        assertEquals(101.5, geometry.valueAtY(geometry.yForValue(101.5)), 1e-9);
    }

    @Test
    @DisplayName("a flat range maps to the middle")
    void flatRange() {
        ChartGeometry geometry = new ChartGeometry(800, 400, 50, 20, 20, 40,
                5, 5, 100.0, 100.0);

        assertEquals(20.0 + geometry.plotHeight() / 2.0,
                geometry.yForValue(100.0), 1e-9);
        assertEquals(50.0 + geometry.plotWidth() / 2.0,
                geometry.xForTick(5), 1e-9);
    }

    @Test
    @DisplayName("nice value ticks stay inside the range")
    void niceTicks() {
        List<Double> ticks = geometry().niceValueTicks();

        assertTrue(ticks.size() >= 2);
        for (double value : ticks) {
            assertTrue(value >= 90.0 - 1e-9 && value <= 110.0 + 1e-9);
        }
    }
}
