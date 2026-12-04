package com.trading.simulation;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.io.CsvEquityCurveWriter;
import com.trading.io.CsvSchemas;
import com.trading.io.CsvTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The equity curve is written on every tick, after matching and valuation, and
 * the per-agent history is recorded for the leaderboard metrics.
 */
class EquityCurveRunnerTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("one aggregate row per tick with total cash, market value, equity and quantity")
    void writesOneRowPerTick() throws Exception {
        SimulationMarket market = MarketBootstrap.create(config());
        Path file = tempDir.resolve("equity_curve_run_test.csv");

        try (CsvEquityCurveWriter writer = new CsvEquityCurveWriter(file)) {
            SimulationRunner runner = new SimulationRunner(market, null, null, writer);
            SimulationReport report = runner.run(3, 0, null);
            assertTrue(report.isComplete());
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(4, rows.size());
        assertEquals(CsvSchemas.EQUITY_CURVE, rows.get(0));
        assertEquals("1", rows.get(1).get(0));
        assertEquals("2", rows.get(2).get(0));
        assertEquals("3", rows.get(3).get(0));
        for (int row = 1; row <= 3; row++) {
            assertEquals("2000.00", rows.get(row).get(2));
            assertEquals("2000.00", rows.get(row).get(3));
            assertEquals("4000.00", rows.get(row).get(4));
            assertEquals("20", rows.get(row).get(5));
        }

        for (Agent agent : market.getAgents().values()) {
            assertEquals(3, agent.getEquityHistory().size());
            assertEquals(2_000.0, agent.getEquityHistory().get(0).getEquity(), 1e-9);
        }
    }

    private AppConfig config() throws IOException {
        String text = """
                stocks=AAPL
                AAPL=100.00
                simulation.steps=3
                simulation.delay.ms=0
                simulation.ticks.per.day=100
                agent.human.count=2
                agent.human.initial.balance=2000.00
                agent.human.strategies=random,random
                agent.human.decide.interval.ticks=1000
                agent.ai.count=0
                agent.initial.shares=AAPL:10
                output.directory=data-test
                """;
        Path file = tempDir.resolve("equity-config.properties");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return ConfigLoader.load(file);
    }
}
