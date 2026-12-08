package com.trading.ui.chart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The display clock is independent of the backend day rollover.
 */
class ChartClockTest {

    @Test
    @DisplayName("1 tick = 1 simulated minute by default")
    void mapping() {
        ChartClock clock = new ChartClock(
                LocalDateTime.of(2026, 1, 1, 9, 30), 1, 20);

        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 30), clock.timeAt(1));
        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 39), clock.timeAt(10));
        assertEquals(5, clock.ticksPerBar(ChartPeriod.MINUTE_5));
        assertEquals(60, clock.ticksPerBar(ChartPeriod.HOUR_1));
    }

    @Test
    @DisplayName("the backend 20-tick day still marks boundaries")
    void dayBoundary() {
        ChartClock clock = new ChartClock(
                LocalDateTime.of(2026, 1, 1, 9, 30), 1, 20);

        assertFalse(clock.isDayBoundary(19));
        assertTrue(clock.isDayBoundary(20));
        assertTrue(clock.isDayBoundary(40));
    }

    @Test
    @DisplayName("periods shorter than a tick are marked unavailable")
    void availability() {
        assertTrue(ChartPeriod.MINUTE_1.isAvailable(1));
        assertFalse(ChartPeriod.MINUTE_5.isAvailable(10));
        assertTrue(ChartPeriod.TICK.isAvailable(10));
    }
}
