package com.trading.ui.chart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Equity aggregation shares the price chart's x-axis and window limit.
 */
class EquityChartDataModelTest {

    private static final ChartClock CLOCK =
            new ChartClock(LocalDateTime.of(2026, 1, 1, 9, 30), 1, 20);

    @Test
    @DisplayName("the last equity value of a 5min bar is kept")
    void keepsLastValuePerBar() {
        EquityChartDataModel model = new EquityChartDataModel(ChartPeriod.MINUTE_5, CLOCK);
        for (int tick = 1; tick <= 6; tick++) {
            model.onEquity(tick, 1000.0 + tick);
        }

        LineSnapshot snapshot = model.snapshot();

        assertEquals(2, snapshot.getPoints().size());
        assertEquals(1005.0, snapshot.getPoints().get(0).getPrice(), 1e-9);
        assertEquals(5, snapshot.getPoints().get(0).getTick());
        assertEquals(1006.0, snapshot.getPoints().get(1).getPrice(), 1e-9);
        assertEquals(10, snapshot.getPoints().get(1).getTick());
        assertEquals(1006.0, snapshot.getLastValue(), 1e-9);
    }

    @Test
    @DisplayName("the equity window is limited to 200 points")
    void equityWindowIsBounded() {
        EquityChartDataModel model = new EquityChartDataModel(ChartPeriod.TICK, CLOCK);
        for (int tick = 1; tick <= 250; tick++) {
            model.onEquity(tick, 1000.0 + tick);
        }

        LineSnapshot snapshot = model.snapshot();

        assertEquals(EquityChartDataModel.MAX_POINTS, snapshot.getPoints().size());
        assertEquals(51, snapshot.getPoints().get(0).getTick());
        assertEquals(250, snapshot.getPoints().get(199).getTick());
        assertEquals(1250.0, snapshot.getLastValue(), 1e-9);
    }

    @Test
    @DisplayName("min and max cover the whole equity curve")
    void extremes() {
        EquityChartDataModel model = new EquityChartDataModel(ChartPeriod.TICK, CLOCK);
        model.onEquity(1, 1000.0);
        model.onEquity(2, 1200.0);
        model.onEquity(3, 800.0);

        LineSnapshot snapshot = model.snapshot();

        assertEquals(800.0, snapshot.getMinValue(), 1e-9);
        assertEquals(1200.0, snapshot.getMaxValue(), 1e-9);
        assertEquals(3, snapshot.getPoints().size());
    }

    @Test
    @DisplayName("empty equity model is empty")
    void empty() {
        EquityChartDataModel model = new EquityChartDataModel(ChartPeriod.MINUTE_1, CLOCK);
        assertTrue(model.isEmpty());
        assertTrue(model.snapshot().isEmpty());
    }
}
