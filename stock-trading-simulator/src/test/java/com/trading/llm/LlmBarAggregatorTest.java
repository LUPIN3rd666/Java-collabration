package com.trading.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tick-to-bar aggregation used by the LLM prompt.
 */
class LlmBarAggregatorTest {

    @Test
    @DisplayName("5m and 15m bars close at the right ticks with OHLC")
    void aggregatesOhlcBars() {
        LlmBarAggregator bars = new LlmBarAggregator();
        double[] prices = {100, 102, 99, 101, 103, 104, 105, 106, 107, 108,
                109, 110, 111, 112, 113, 114, 115, 116, 117, 118};
        for (int tick = 1; tick <= prices.length; tick++) {
            bars.update(tick, Map.of("AAPL", prices[tick - 1]));
        }

        List<LlmBar> fiveMinute = bars.bars("AAPL", LlmBarAggregator.PERIOD_5M, 10);
        assertEquals(4, fiveMinute.size(), "ticks 5, 10, 15 and 20 close four 5m bars");
        LlmBar first = fiveMinute.get(0);
        assertEquals(1, first.getStartTick());
        assertEquals(100.0, first.getOpen(), 1e-9);
        assertEquals(103.0, first.getHigh(), 1e-9);
        assertEquals(99.0, first.getLow(), 1e-9);
        assertEquals(103.0, first.getClose(), 1e-9);

        List<LlmBar> fifteenMinute = bars.bars("AAPL", LlmBarAggregator.PERIOD_15M, 10);
        assertEquals(1, fifteenMinute.size(), "only tick 15 closes a 15m bar");
        assertEquals(100.0, fifteenMinute.get(0).getOpen(), 1e-9);
        assertEquals(113.0, fifteenMinute.get(0).getClose(), 1e-9);
    }

    @Test
    @DisplayName("bars sum the per-tick volume")
    void barVolumeIsSummed() {
        LlmBarAggregator bars = new LlmBarAggregator();
        for (int tick = 1; tick <= 5; tick++) {
            bars.update(tick, Map.of("AAPL", 100.0 + tick), Map.of("AAPL", (long) tick));
        }

        List<LlmBar> bars5 = bars.bars("AAPL", LlmBarAggregator.PERIOD_5M, 1);
        assertEquals(1, bars5.size());
        assertEquals(15L, bars5.get(0).getVolume());
    }

    @Test
    @DisplayName("moving averages use tick closes and return NaN while warming up")
    void movingAverageWarmsUp() {
        LlmBarAggregator bars = new LlmBarAggregator();
        bars.update(1, Map.of("AAPL", 10.0));
        bars.update(2, Map.of("AAPL", 20.0));
        bars.update(3, Map.of("AAPL", 30.0));

        assertEquals(20.0, bars.movingAverage("AAPL", 3), 1e-9);
        assertTrue(Double.isNaN(bars.movingAverage("AAPL", 5)));
    }

    @Test
    @DisplayName("bar close detection is deterministic")
    void barCloseDetection() {
        assertTrue(LlmBarAggregator.isBarClose(5, 5));
        assertTrue(LlmBarAggregator.isBarClose(5, 10));
        assertFalse(LlmBarAggregator.isBarClose(5, 6));
        assertTrue(LlmBarAggregator.isBarClose(15, 15));
        assertFalse(LlmBarAggregator.isBarClose(15, 10));
    }

    @Test
    @DisplayName("update is idempotent for a repeated tick")
    void repeatedTickIsIgnored() {
        LlmBarAggregator bars = new LlmBarAggregator();
        bars.update(1, map(100.0));
        bars.update(1, map(999.0));
        assertEquals(100.0, bars.movingAverage("AAPL", 1), 1e-9);
    }

    private static Map<String, Double> map(double price) {
        Map<String, Double> prices = new LinkedHashMap<>();
        prices.put("AAPL", price);
        return prices;
    }
}
