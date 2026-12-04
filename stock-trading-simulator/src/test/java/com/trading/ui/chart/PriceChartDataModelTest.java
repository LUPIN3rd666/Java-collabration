package com.trading.ui.chart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure data-layer tests: OHLC aggregation, sliding window, extremes.
 */
class PriceChartDataModelTest {

    private static final ChartClock CLOCK =
            new ChartClock(LocalDateTime.of(2026, 1, 1, 9, 30), 1, 20);

    @Test
    @DisplayName("5min bars aggregate open/high/low/close and volume")
    void aggregatesOhlcAndVolume() {
        PriceChartDataModel model = new PriceChartDataModel(ChartPeriod.MINUTE_5, CLOCK);

        double[] prices = {100, 102, 99, 101, 103, 104, 103, 105, 102, 106};
        long[] volumes = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        for (int i = 0; i < prices.length; i++) {
            model.onTick(i + 1, prices[i], volumes[i]);
        }

        ChartSnapshot snapshot = model.snapshot();
        List<Candle> bars = snapshot.getBars();
        assertEquals(2, bars.size());

        Candle first = bars.get(0);
        assertEquals(1, first.getStartTick());
        assertEquals(5, first.getEndTick());
        assertEquals(100.0, first.getOpen(), 1e-9);
        assertEquals(103.0, first.getHigh(), 1e-9);
        assertEquals(99.0, first.getLow(), 1e-9);
        assertEquals(103.0, first.getClose(), 1e-9);
        assertEquals(15, first.getVolume());

        Candle second = bars.get(1);
        assertEquals(6, second.getStartTick());
        assertEquals(10, second.getEndTick());
        assertEquals(104.0, second.getOpen(), 1e-9);
        assertEquals(106.0, second.getHigh(), 1e-9);
        assertEquals(102.0, second.getLow(), 1e-9);
        assertEquals(106.0, second.getClose(), 1e-9);
        assertEquals(40, second.getVolume());

        assertEquals(99.0, snapshot.getMinPrice(), 1e-9);
        assertEquals(106.0, snapshot.getMaxPrice(), 1e-9);
        assertEquals(40, snapshot.getMaxVolume());
        assertEquals(10, snapshot.getLastTick());
        assertEquals(2, snapshot.getIndicators().getMa5().size());
    }

    @Test
    @DisplayName("line mode keeps one point per tick")
    void tickPeriodKeepsLinePoints() {
        PriceChartDataModel model = new PriceChartDataModel(ChartPeriod.TICK, CLOCK);
        model.onTick(1, 100.0, 1);
        model.onTick(2, 101.0, 2);
        model.onTick(3, 100.5, 3);

        ChartSnapshot snapshot = model.snapshot();

        assertEquals(3, snapshot.getBars().size());
        assertEquals(3, snapshot.getLinePoints().size());
        assertEquals(101.0, snapshot.getLinePoints().get(1).getPrice(), 1e-9);
        assertEquals(3, snapshot.getLinePoints().get(2).getTick());
    }

    @Test
    @DisplayName("the window keeps only the latest 200 bars and points")
    void slidingWindowIsBounded() {
        PriceChartDataModel model = new PriceChartDataModel(ChartPeriod.TICK, CLOCK);
        for (int tick = 1; tick <= 250; tick++) {
            model.onTick(tick, 100.0 + tick, 1);
        }

        ChartSnapshot snapshot = model.snapshot();

        assertEquals(PriceChartDataModel.MAX_BARS, snapshot.getBars().size());
        assertEquals(51, snapshot.getBars().get(0).getStartTick());
        assertEquals(250, snapshot.getBars().get(snapshot.getBars().size() - 1).getEndTick());
        assertEquals(PriceChartDataModel.MAX_LINE_POINTS, snapshot.getLinePoints().size());
        assertEquals(51, snapshot.getLinePoints().get(0).getTick());
    }

    @Test
    @DisplayName("15min period joins ticks into the correct bar boundaries")
    void fifteenMinutePeriod() {
        PriceChartDataModel model = new PriceChartDataModel(ChartPeriod.MINUTE_15, CLOCK);
        for (int tick = 1; tick <= 20; tick++) {
            model.onTick(tick, 100.0, 1);
        }

        ChartSnapshot snapshot = model.snapshot();
        assertEquals(2, snapshot.getBars().size());
        assertEquals(15, snapshot.getBars().get(0).getEndTick());
        assertEquals(16, snapshot.getBars().get(1).getStartTick());
        assertEquals(20, snapshot.getBars().get(1).getEndTick());
    }

    @Test
    @DisplayName("empty model returns an empty snapshot")
    void emptyModel() {
        PriceChartDataModel model = new PriceChartDataModel(ChartPeriod.MINUTE_1, CLOCK);
        ChartSnapshot snapshot = model.snapshot();

        assertTrue(snapshot.isEmpty());
        assertTrue(model.isEmpty());
        assertEquals(0, snapshot.getFirstTick());
        assertFalse(snapshot.getLastPrice() > 0);
    }
}
