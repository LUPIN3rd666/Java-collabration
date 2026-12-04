package com.trading.ui.chart;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MA/MACD math must be silent for insufficient windows and aligned with bars.
 */
class IndicatorCalculatorTest {

    @Test
    @DisplayName("SMA is NaN until the window is complete")
    void smaWindow() {
        List<Double> values = List.of(1.0, 2.0, 3.0, 4.0, 5.0, 6.0);
        List<Double> sma = IndicatorCalculator.sma(values, 5);

        assertEquals(6, sma.size());
        assertTrue(Double.isNaN(sma.get(0)));
        assertTrue(Double.isNaN(sma.get(3)));
        assertEquals(3.0, sma.get(4), 1e-9);
        assertEquals(4.0, sma.get(5), 1e-9);
    }

    @Test
    @DisplayName("MA5/10/20 and MACD are aligned to the input length")
    void alignedSeries() {
        List<Double> closes = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            closes.add(100.0 + i);
        }

        IndicatorSeries series = IndicatorCalculator.compute(closes);

        assertEquals(40, series.getMa5().size());
        assertEquals(40, series.getMa10().size());
        assertEquals(40, series.getMa20().size());
        assertEquals(40, series.getDif().size());
        assertEquals(40, series.getDea().size());
        assertEquals(40, series.getHist().size());

        assertTrue(Double.isNaN(series.getDif().get(24)));
        assertTrue(Double.isFinite(series.getDif().get(26)));
        assertTrue(Double.isFinite(series.getHist().get(30)));
    }

    @Test
    @DisplayName("flat prices produce zero MACD and a finite DIF")
    void flatMarket() {
        List<Double> closes = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            closes.add(100.0);
        }
        IndicatorSeries series = IndicatorCalculator.compute(closes);

        assertEquals(0.0, series.getDif().get(39), 1e-9);
        assertEquals(0.0, series.getDea().get(39), 1e-9);
        assertEquals(0.0, series.getHist().get(39), 1e-9);
    }

    @Test
    @DisplayName("too few bars stays silent (NaN), not an exception")
    void insufficientBars() {
        List<Double> closes = List.of(100.0, 101.0, 102.0, 103.0, 104.0);
        IndicatorSeries series = IndicatorCalculator.compute(closes);

        assertEquals(5, series.getMa5().size());
        assertTrue(Double.isNaN(series.getMa20().get(4)));
        assertTrue(series.getDif().stream().allMatch(value -> Double.isNaN(value)));
        assertFalse(series.isEmpty());
    }

    @Test
    @DisplayName("empty input returns empty series")
    void emptyInput() {
        assertTrue(IndicatorCalculator.compute(List.of()).isEmpty());
    }
}
