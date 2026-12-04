package com.trading.simulation;

import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.io.CsvMarketSnapshotWriter;
import com.trading.io.CsvSchemas;
import com.trading.io.CsvTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Market snapshot gating, interval and value semantics.
 */
class MarketSnapshotRunnerTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("interval=10 samples ticks 10 and 20 with total cash and position totals")
    void samplesEveryTenTicks() throws Exception {
        SimulationMarket market = market(config(true, 10, "enabled-10"));
        List<MarketSnapshotEvent> snapshots = new ArrayList<>();

        SimulationRunner runner = new SimulationRunner(market, null, snapshots::add);
        SimulationReport report = runner.run(20, 0, null);

        assertTrue(report.isComplete());
        assertEquals(2, snapshots.size());
        assertEquals(10, snapshots.get(0).getTick());
        assertEquals(20, snapshots.get(1).getTick());
        for (MarketSnapshotEvent snapshot : snapshots) {
            assertEquals("AAPL", snapshot.getSymbol());
            assertEquals(100.0, snapshot.getLastPrice(), 1e-9);
            assertEquals(2_000.0, snapshot.getTotalCash(), 1e-9);
            assertEquals(20, snapshot.getTotalPositionQty(),
                    "two agents holding 10 shares each must sum to 20");
        }
    }

    @Test
    @DisplayName("enabled=false produces no snapshots")
    void disabledProducesNothing() throws Exception {
        SimulationMarket market = market(config(false, 10, "disabled"));
        List<MarketSnapshotEvent> snapshots = new ArrayList<>();

        new SimulationRunner(market, null, snapshots::add).run(20, 0, null);

        assertTrue(snapshots.isEmpty());
    }

    @Test
    @DisplayName("interval=0 disables sampling even when enabled=true")
    void zeroIntervalProducesNothing() throws Exception {
        SimulationMarket market = market(config(true, 0, "interval-0"));
        List<MarketSnapshotEvent> snapshots = new ArrayList<>();

        new SimulationRunner(market, null, snapshots::add).run(20, 0, null);

        assertTrue(snapshots.isEmpty());
    }

    @Test
    @DisplayName("the CSV file has one header and one row for each sampling tick")
    void writesHeaderOnceAndTwoRows() throws Exception {
        SimulationMarket market = market(config(true, 10, "file-10"));
        Path file = tempDir.resolve("market_snapshot_run_test.csv");

        try (CsvMarketSnapshotWriter writer = new CsvMarketSnapshotWriter(file)) {
            new SimulationRunner(market, null, writer).run(20, 0, null);
        }

        List<List<String>> rows = CsvTestSupport.parse(
                Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(3, rows.size());
        assertEquals(CsvSchemas.MARKET_SNAPSHOT, rows.get(0));
        assertEquals("10", rows.get(1).get(0));
        assertEquals("20", rows.get(2).get(0));
        assertEquals("2000.00", rows.get(1).get(4));
        assertEquals("20", rows.get(1).get(5));
    }

    private SimulationMarket market(AppConfig config) {
        return MarketBootstrap.create(config);
    }

    private AppConfig config(boolean enabled, int interval, String name) throws IOException {
        String text = """
                stocks=AAPL
                AAPL=100.00
                simulation.steps=20
                simulation.delay.ms=0
                simulation.ticks.per.day=100
                agent.human.count=2
                agent.human.initial.balance=2000.00
                agent.human.strategies=random,random
                agent.human.decide.interval.ticks=1000
                agent.ai.count=0
                agent.initial.shares=AAPL:10
                market.snapshot.enabled=%s
                market.snapshot.interval=%d
                output.directory=data-test
                """.formatted(enabled, interval);
        Path file = tempDir.resolve("config-" + name + ".properties");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return ConfigLoader.load(file);
    }
}
