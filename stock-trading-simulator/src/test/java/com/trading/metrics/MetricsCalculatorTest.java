package com.trading.metrics;

import com.trading.model.ClosedTrade;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Hand-computed checks for the metrics definitions and edge cases.
 */
class MetricsCalculatorTest {

    @Test
    @DisplayName("max drawdown uses the running peak and supports a zero equity point")
    void maxDrawdown() {
        List<EquityPoint> points = List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 120),
                new EquityPoint(3, 90),
                new EquityPoint(4, 110));

        assertEquals(0.25, MetricsCalculator.maxDrawdown(points), 1e-12);
        assertEquals(1.0, MetricsCalculator.maxDrawdown(List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 50),
                new EquityPoint(3, 0))), 1e-12);
        assertEquals(0.0, MetricsCalculator.maxDrawdown(List.of()), 1e-12);
    }

    @Test
    @DisplayName("Sharpe annualizes periodic returns and returns 0 when std is zero")
    void sharpeRatio() {
        List<EquityPoint> points = List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 110),
                new EquityPoint(3, 99),
                new EquityPoint(4, 118.8));

        // returns 0.10, -0.10, 0.20; sample std ≈ 0.15275; ratio ≈ 6.93
        assertEquals(6.93, MetricsCalculator.sharpeRatio(points, 252, 1), 0.01);
        assertEquals(0.0, MetricsCalculator.sharpeRatio(List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 100),
                new EquityPoint(3, 100)), 252, 1), 1e-12);
        assertEquals(0.0, MetricsCalculator.sharpeRatio(points, 0, 1), 1e-12);
    }

    @Test
    @DisplayName("Sharpe uses the last equity of each simulated day")
    void sharpeUsesDailyCloses() {
        List<EquityPoint> points = List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 110),
                new EquityPoint(3, 99),
                new EquityPoint(4, 108.9),
                new EquityPoint(5, 120),
                new EquityPoint(6, 132));

        // daily closes: 110, 108.9, 132 → returns -1%, +21.21%
        assertEquals(10.21, MetricsCalculator.sharpeRatio(points, 252, 2), 0.05);
    }

    @Test
    @DisplayName("win rate ignores open positions and handles no trades")
    void winRate() {
        assertEquals(2.0 / 3.0, MetricsCalculator.winRate(List.of(
                closed(10), closed(-5), closed(3))), 1e-12);
        assertEquals(0.0, MetricsCalculator.winRate(List.of()), 1e-12);
    }

    @Test
    @DisplayName("turnover is traded notional divided by average equity")
    void turnover() {
        List<EquityPoint> points = List.of(
                new EquityPoint(1, 100),
                new EquityPoint(2, 200));

        assertEquals(2.0, MetricsCalculator.turnoverRate(points, 300), 1e-12);
        assertEquals(0.0, MetricsCalculator.turnoverRate(List.of(), 300), 1e-12);
        assertEquals(0.0, MetricsCalculator.turnoverRate(List.of(
                new EquityPoint(1, 0)), 300), 1e-12);
    }

    @Test
    @DisplayName("calculate combines drawdown, win rate, turnover and count")
    void calculateCombinesMetrics() {
        Metrics metrics = MetricsCalculator.calculate(
                List.of(new EquityPoint(1, 100),
                        new EquityPoint(2, 120),
                        new EquityPoint(3, 90)),
                List.of(closed(10), closed(-5)),
                300,
                252,
                1);

        assertEquals(0.25, metrics.getMaxDrawdown(), 1e-12);
        assertEquals(0.5, metrics.getWinRate(), 1e-12);
        assertEquals(2, metrics.getClosedTradeCount());
        assertEquals(300.0 / ((100 + 120 + 90) / 3.0), metrics.getTurnoverRate(), 1e-12);
    }

    private static ClosedTrade closed(double pnl) {
        return new ClosedTrade("AI_1", "AAPL", 100, 100, 110, pnl, LocalDateTime.now());
    }
}
