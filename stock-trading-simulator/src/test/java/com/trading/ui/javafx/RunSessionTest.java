package com.trading.ui.javafx;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.simulation.SimulationReport;
import com.trading.ui.chart.ChartClock;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.service.UiLogService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RunSession is deliberately JavaFX-free; this test verifies the fresh market,
 * callback wiring and chart snapshot after a completed run.
 */
class RunSessionTest {

    @Test
    @DisplayName("a session runs a fresh market and publishes chart data")
    void runSessionCompletes() throws Exception {
        AppConfig config = ConfigLoader.loadDefault();
        ChartClock clock = ChartClock.defaultClock(1, config.getTicksPerDay());
        UiLogService log = new UiLogService();
        log.setTraceId("RUN-SESSION-TEST");

        try (RunSession session = new RunSession(config, clock, "RUN-SESSION-TEST", log)) {
            SimulationReport report = session.getRunner().run(
                    10, 0, session.getCallback(), () -> false);

            assertEquals(10, report.getStepsCompleted());
            MarketUiSnapshot snapshot = session.getCollector().snapshot();
            assertEquals(10, snapshot.getTick());
            assertEquals(25, snapshot.getLeaderboard().size());
            assertFalse(snapshot.priceChart("AAPL",
                    com.trading.ui.chart.ChartPeriod.MINUTE_1).isEmpty());
            String firstAgent = snapshot.getLeaderboard().get(0).getAgentId();
            assertFalse(snapshot.equityChart(firstAgent,
                    com.trading.ui.chart.ChartPeriod.MINUTE_1).isEmpty());
        }

        log.drain();
        assertFalse(log.historySnapshot().isEmpty());
        assertTrue(log.historySnapshot().stream()
                .anyMatch(entry -> entry.getMessage().contains("Run 完成")));
    }
}
