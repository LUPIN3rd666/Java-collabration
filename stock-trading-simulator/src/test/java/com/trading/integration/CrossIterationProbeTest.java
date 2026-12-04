package com.trading.integration;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.BlackSwanPlan;
import com.trading.config.ConfigLoader;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.engine.MatchingEngine;
import com.trading.io.CsvTradeRecorder;
import com.trading.model.AgentType;
import com.trading.model.ClosedTrade;
import com.trading.model.FeeSchedule;
import com.trading.model.Side;
import com.trading.simulation.Agent;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationReport;
import com.trading.simulation.SimulationRunner;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.RiskControlWrapper;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import com.trading.ui.console.ConsoleApp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-iteration regression probes for the final report.
 *
 * <p>They run in the normal test suite (and in the defect gate) and lock the
 * fixes for self-trade cost basis, Console run isolation, event-listener
 * isolation, strategy state reset and fee reconciliation.</p>
 */
class CrossIterationProbeTest {

    @Test
    // DEF-001: engine captures the seller's average cost after adding the buyer's self-trade shares
    @DisplayName("PROBE: self-trade closed P&L must use the pre-trade cost basis")
    void selfTradeClosedPnlUsesPreTradeCost() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("T", 20_000);
        engine.endowShares("T", "AAPL", 100, 50.0);

        engine.submitLimitOrder("T", "AAPL", Side.SELL, 100.00, 100);
        engine.submitLimitOrder("T", "AAPL", Side.BUY, 100.00, 100);

        assertEquals(1, engine.getClosedTrades().size());
        ClosedTrade closed = engine.getClosedTrades().get(0);
        System.out.println("PROBE self-trade: entry=" + closed.getEntryPrice()
                + " pnl=" + closed.getRealizedPnl());
        assertEquals(50.00, closed.getEntryPrice(), 1e-9);
        assertEquals(5_000.00, closed.getRealizedPnl(), 1e-6);
    }

    @Test
    // DEF-003: SimulationMarket.fire does not isolate a throwing event listener
    @DisplayName("PROBE: a throwing market-event listener must not abort the tick")
    void throwingEventListenerDoesNotAbortRun() throws InterruptedException {
        AgentConfig agentConfig = new AgentConfig("H", AgentType.AI, 100_000,
                Map.of(), "test", 1);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("H", 100_000);
        Agent agent = new Agent(agentConfig, new HoldStrategy());
        AppConfig config = config(List.of(agentConfig),
                List.of(new BlackSwanPlan(1, "AAPL", -5.0)), 100);
        SimulationMarket market = new SimulationMarket(config, engine, Map.of("H", agent));
        market.addEventListener(event -> {
            throw new IllegalStateException("listener boom");
        });

        SimulationRunner runner = new SimulationRunner(market);
        SimulationReport report = runner.run(1, 0, null);
        assertEquals(1, report.getStepsCompleted());
    }

    @Test
    // DEF-004: RiskControlWrapper fill/cooldown state is not reset by Agent.resetRuntimeState
    @DisplayName("PROBE: risk cooldown must not leak into a fresh run on the same runner")
    void riskCooldownDoesNotLeakAcrossRuns() throws InterruptedException {
        RiskControlConfig risk = new RiskControlConfig(
                true, 100, 100, 0, 5, 100, 100);
        AgentConfig sellerConfig = new AgentConfig("A", AgentType.AI, 100_000,
                Map.of(), "test", 1, false, risk, StrategyParameters.defaults());
        AgentConfig buyerConfig = new AgentConfig("B", AgentType.AI, 100_000,
                Map.of(), "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults());

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        engine.addAccount("B", 100_000);
        engine.endowShares("A", "AAPL", 200, 100.0);

        RiskControlWrapper wrapper = new RiskControlWrapper(
                "A", new SellOnceStrategy(), risk);
        engine.addListener(wrapper);
        Agent seller = new Agent(sellerConfig, wrapper);
        Agent buyer = new Agent(buyerConfig, new BuyOnceStrategy());

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("A", seller);
        agents.put("B", buyer);
        SimulationMarket market = new SimulationMarket(
                config(List.of(sellerConfig, buyerConfig), List.of(), 100),
                engine, agents);

        SimulationRunner runner = new SimulationRunner(market);
        SimulationReport first = runner.run(1, 0, null);
        assertEquals(1, first.getTradeCount());
        assertTrue(wrapper.getTrackedFillCount() > 0);

        SimulationReport second = runner.run(1, 0, null);
        System.out.println("PROBE risk leak: second trade count=" + second.getTradeCount()
                + " trackedFills=" + wrapper.getTrackedFillCount());
        assertEquals(1, second.getTradeCount(),
                "a new run must not inherit the previous run's fill cooldown");
    }

    @Test
    // DEF-002: each Console simulation must write an independent run directory
    @DisplayName("PROBE: two Console runs must not mix tick rows")
    void consoleRunsWriteIndependentCsv(@TempDir Path tempDir) throws Exception {
        Path output = tempDir.resolve("out");
        Path configFile = tempDir.resolve("config.properties");
        Files.writeString(configFile, """
                stocks=AAPL
                AAPL=100.00
                agent.human.count=1
                agent.human.initial.balance=10000.00
                agent.human.strategies=random
                agent.ai.count=0
                agent.initial.shares=AAPL:10
                market.snapshot.enabled=false
                output.directory=%s
                """.formatted(output.toString().replace('\\', '/')),
                StandardCharsets.UTF_8);

        AppConfig config = ConfigLoader.load(configFile);
        SimulationMarket market = MarketBootstrap.create(config);
        String script = "8\n3\n0\n8\n3\n0\n0\n";
        try (ConsoleApp app = new ConsoleApp(market,
                new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(OutputStream.nullOutputStream()))) {
            app.run();
        }

        Path session;
        try (Stream<Path> paths = Files.list(output)) {
            session = paths.filter(Files::isDirectory).findFirst().orElseThrow();
        }

        for (int run = 1; run <= 2; run++) {
            Path runDirectory = session.resolve("run_" + run);
            assertTrue(Files.isDirectory(runDirectory),
                    "each Console simulation needs its own run directory: " + runDirectory);
            List<Path> curves;
            try (Stream<Path> files = Files.list(runDirectory)) {
                curves = files.filter(path -> path.getFileName().toString()
                        .startsWith("equity_curve_")).toList();
            }
            assertEquals(1, curves.size(), "one equity curve per run");
            List<Integer> ticks = Files.readAllLines(curves.get(0)).stream().skip(1)
                    .map(line -> Integer.parseInt(line.substring(0, line.indexOf(','))))
                    .toList();
            assertEquals(List.of(1, 2, 3), ticks,
                    "ticks inside one run must be 1..N without the previous run");
        }

        try (Stream<Path> files = Files.list(session)) {
            List<Path> rootCurves = files.filter(path -> path.getFileName().toString()
                    .startsWith("equity_curve_")).toList();
            for (Path rootCurve : rootCurves) {
                assertEquals(1, Files.readAllLines(rootCurve).size(),
                        "the manual/session-root equity curve must be header-only; "
                                + "simulation ticks belong to run_1/run_2");
            }
        }
    }

    @Test
    // DEF-005: aggregate and per-side fee columns are rounded independently in trades.csv
    @DisplayName("PROBE: trades.csv fee columns must reconcile to the cent")
    void csvFeeColumnsReconcileExactly(@TempDir Path tempDir) throws Exception {
        FeeSchedule fees = new FeeSchedule(0.0003, 0.0005, 0.00001);
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), fees);
        engine.addAccount("buyer", 20_000);
        engine.addAccount("seller", 20_000);
        engine.endowShares("seller", "AAPL", 100, 100.0);

        Path file = tempDir.resolve("trades.csv");
        try (CsvTradeRecorder recorder = new CsvTradeRecorder(file)) {
            engine.addListener(recorder);
            engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.10, 100);
            engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.10, 100);
        }

        List<String> lines = Files.readAllLines(file);
        String[] columns = lines.get(1).split(",");
        double aggregateCommission = Double.parseDouble(columns[7]);
        double buyerCommission = Double.parseDouble(columns[14]);
        double sellerCommission = Double.parseDouble(columns[15]);
        System.out.println("PROBE fee rounding: aggregate=" + aggregateCommission
                + " perSide=" + buyerCommission + "+" + sellerCommission);
        assertEquals(aggregateCommission, buyerCommission + sellerCommission, 1e-9);
    }

    private static AppConfig config(List<AgentConfig> agents,
                                    List<BlackSwanPlan> plans,
                                    int ticksPerDay) {
        return new AppConfig(
                Map.of("AAPL", 100.0),
                Set.of(),
                agents,
                10,
                ticksPerDay,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                plans,
                42,
                Path.of("data-probe"),
                null);
    }

    private static final class HoldStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "hold";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.hold("hold");
        }
    }

    private static final class SellOnceStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "sell";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.sell("AAPL", 100.00, 100, "sell");
        }
    }

    private static final class BuyOnceStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "buy";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.buy("AAPL", 100.00, 100, "buy");
        }
    }
}

