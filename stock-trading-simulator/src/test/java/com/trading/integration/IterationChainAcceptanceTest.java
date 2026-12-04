package com.trading.integration;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.engine.MatchingEngine;
import com.trading.io.CsvAgentErrorRecorder;
import com.trading.io.CsvEquityCurveWriter;
import com.trading.io.CsvEventRecorder;
import com.trading.io.CsvMarketSnapshotWriter;
import com.trading.io.CsvOrderRecorder;
import com.trading.io.CsvReportWriter;
import com.trading.io.CsvSchemas;
import com.trading.io.CsvTestSupport;
import com.trading.io.CsvTradeRecorder;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.Side;
import com.trading.simulation.Agent;
import com.trading.simulation.Leaderboard;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationReport;
import com.trading.simulation.SimulationRunner;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end acceptance for iterations 1-4 running as one incremental system.
 *
 * <p>The tests deliberately use the real bootstrap / runner / engine / CSV
 * writers rather than isolated mocks. They cover the happy path and the
 * boundary/isolation behaviours that are expected to work in the current
 * delivery.</p>
 */
class IterationChainAcceptanceTest {

    @Test
    @DisplayName("IT-01: config -> bootstrap -> runner -> engine -> all CSV -> leaderboard")
    void fullChainWritesConsistentContracts(@TempDir Path tempDir) throws Exception {
        Path configFile = tempDir.resolve("config.properties");
        Files.writeString(configFile, """
                stocks=AAPL,GOOGL
                AAPL=100.00
                GOOGL=50.00
                simulation.steps=12
                simulation.ticks.per.day=5
                simulation.delay.ms=0
                simulation.seed=7
                simulation.price.bound.percent=2.0
                agent.human.count=1
                agent.human.initial.balance=100000.00
                agent.human.strategies=random
                agent.ai.count=1
                agent.ai.initial.balance=100000.00
                agent.ai.strategies=random
                agent.initial.shares=AAPL:100,GOOGL:100
                blackswan.events=5:AAPL:-20
                market.snapshot.enabled=true
                market.snapshot.interval=3
                metrics.annualizationFactor=252
                output.directory=%s
                """.formatted(tempDir.resolve("data").toString()),
                StandardCharsets.UTF_8);
        AppConfig config = ConfigLoader.load(configFile);
        SimulationMarket market = MarketBootstrap.create(config);

        Path session = tempDir.resolve("session");
        Files.createDirectories(session);
        Path orders = session.resolve("orders.csv");
        Path trades = session.resolve("trades.csv");
        Path events = session.resolve("events.csv");
        Path errors = session.resolve("agent_errors.csv");
        Path snapshots = session.resolve("market_snapshot.csv");
        Path equity = session.resolve("equity_curve.csv");

        SimulationReport report;
        try (CsvOrderRecorder orderRecorder = new CsvOrderRecorder(orders);
             CsvTradeRecorder tradeRecorder = new CsvTradeRecorder(trades);
             CsvEventRecorder eventRecorder = new CsvEventRecorder(events);
             CsvAgentErrorRecorder errorRecorder = new CsvAgentErrorRecorder(errors);
             CsvMarketSnapshotWriter snapshotWriter = new CsvMarketSnapshotWriter(snapshots);
             CsvEquityCurveWriter equityWriter = new CsvEquityCurveWriter(equity)) {
            market.getEngine().addListener(orderRecorder);
            market.getEngine().addListener(tradeRecorder);
            market.addEventListener(eventRecorder);

            SimulationRunner runner = new SimulationRunner(
                    market, errorRecorder, snapshotWriter, equityWriter);
            report = runner.run(12, 0, null);
        }

        assertEquals(12, report.getStepsCompleted());
        assertTrue(report.getTradeCount() > 0, "the random chain must execute at least one trade");

        assertHeader(orders, CsvSchemas.ORDERS);
        assertHeader(trades, CsvSchemas.TRADES);
        assertHeader(events, CsvSchemas.EVENTS);
        assertHeader(errors, CsvSchemas.AGENT_ERRORS);
        assertHeader(snapshots, CsvSchemas.MARKET_SNAPSHOT);
        assertHeader(equity, CsvSchemas.EQUITY_CURVE);

        List<List<String>> tradeRows = readCsv(trades);
        assertTrue(tradeRows.size() > 1);
        for (List<String> row : tradeRows.subList(1, tradeRows.size())) {
            assertEquals(CsvSchemas.TRADES.size(), row.size());
            double commission = Double.parseDouble(row.get(7));
            double stampTax = Double.parseDouble(row.get(8));
            double transfer = Double.parseDouble(row.get(9));
            double buyerCommission = Double.parseDouble(row.get(14));
            double sellerCommission = Double.parseDouble(row.get(15));
            double buyerTransfer = Double.parseDouble(row.get(16));
            double sellerTransfer = Double.parseDouble(row.get(17));
            double sellerStamp = Double.parseDouble(row.get(18));
            assertEquals(commission, buyerCommission + sellerCommission, 1e-6,
                    "aggregate and per-side fee columns must reconcile");
            assertEquals(transfer, buyerTransfer + sellerTransfer, 1e-6,
                    "aggregate and per-side fee columns must reconcile");
            assertEquals(stampTax, sellerStamp, 1e-6);
        }

        List<List<String>> equityRows = readCsv(equity);
        assertEquals(13, equityRows.size(), "header + 12 ticks");
        for (int i = 1; i <= 12; i++) {
            assertEquals(String.valueOf(i), equityRows.get(i).get(0));
        }

        List<List<String>> snapshotRows = readCsv(snapshots);
        assertEquals(1 + 4 * 2, snapshotRows.size(), "ticks 3,6,9,12 x 2 symbols");
        Set<String> snapshotTicks = snapshotRows.stream().skip(1)
                .map(row -> row.get(0)).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("3", "6", "9", "12"), snapshotTicks);

        List<List<String>> eventRows = readCsv(events);
        assertTrue(eventRows.size() > 1);
        List<List<String>> blackSwan = eventRows.stream()
                .filter(row -> row.get(1).equals("BLACK_SWAN") && row.get(2).equals("AAPL"))
                .toList();
        assertEquals(1, blackSwan.size());
        assertEquals("5", blackSwan.get(0).get(0));
        assertEquals("-20.0000", blackSwan.get(0).get(3));
        assertEquals("-10.0000", blackSwan.get(0).get(4),
                "appliedPercent is measured against preClose, so the clamp is exactly -10%");

        List<List<String>> orderRows = readCsv(orders);
        assertTrue(orderRows.size() > 1);
        for (List<String> row : orderRows.subList(1, orderRows.size())) {
            assertEquals(CsvSchemas.ORDERS.size(), row.size());
            assertFalse(row.get(11).isBlank(), "rationale must be persisted");
        }

        Path leaderboard = CsvReportWriter.writeLeaderboard(session, Leaderboard.rank(market));
        assertHeader(leaderboard, CsvSchemas.LEADERBOARD);
        List<List<String>> leaderboardRows = readCsv(leaderboard);
        assertEquals(3, leaderboardRows.size(), "header + 2 agents");
        assertEquals(2, market.getAgentIds().size());
    }

    @Test
    @DisplayName("IT-02: a strategy exception halts only that agent and persists one error per tick")
    void strategyFailureIsIsolated(@TempDir Path tempDir) throws Exception {
        AgentConfig badConfig = new AgentConfig("BAD", AgentType.AI, 100_000,
                Map.of(), "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults());
        AgentConfig goodConfig = new AgentConfig("GOOD", AgentType.AI, 100_000,
                Map.of(), "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults());

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("BAD", 100_000);
        engine.addAccount("GOOD", 100_000);

        Agent bad = new Agent(badConfig, new ThrowingStrategy());
        Agent good = new Agent(goodConfig, new HoldStrategy());
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("BAD", bad);
        agents.put("GOOD", good);
        SimulationMarket market = new SimulationMarket(
                config(List.of(badConfig, goodConfig), 100), engine, agents);

        Path errors = tempDir.resolve("agent_errors.csv");
        try (CsvAgentErrorRecorder recorder = new CsvAgentErrorRecorder(errors)) {
            SimulationRunner runner = new SimulationRunner(market, recorder, null);
            SimulationReport report = runner.run(4, 0, null);
            assertEquals(4, report.getStepsCompleted());
        }

        assertTrue(bad.isHalted());
        assertFalse(good.isHalted());
        List<List<String>> rows = readCsv(errors);
        assertEquals(1 + 3, rows.size(), "three consecutive failures, one row each");
        assertEquals("true", rows.get(3).get(6));
        assertEquals("BAD", rows.get(1).get(1));
    }

    @Test
    @DisplayName("IT-03: a scheduled black swan is broadcast per symbol and respects the daily band")
    void scheduledBlackSwanIsPerSymbol(@TempDir Path tempDir) throws Exception {
        AgentConfig agentConfig = new AgentConfig("H", AgentType.AI, 100_000,
                Map.of(), "test", 1);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 50.0));
        engine.addAccount("H", 100_000);
        Agent agent = new Agent(agentConfig, new HoldStrategy());
        AppConfig withEvent = config(List.of(agentConfig), 100,
                List.of(new com.trading.config.BlackSwanPlan(2, null, -30.0)));
        SimulationMarket eventMarket = new SimulationMarket(withEvent, engine, Map.of("H", agent));

        Path events = tempDir.resolve("events.csv");
        try (CsvEventRecorder recorder = new CsvEventRecorder(events)) {
            eventMarket.addEventListener(recorder);
            SimulationRunner runner = new SimulationRunner(eventMarket, null, null);
            runner.run(2, 0, null);
        }

        List<List<String>> rows = readCsv(events);
        assertEquals(1 + 2, rows.size(), "one row per affected symbol");
        assertEquals(Set.of("AAPL", "GOOGL"), rows.stream().skip(1)
                .map(row -> row.get(2)).collect(java.util.stream.Collectors.toSet()));
        assertEquals(90.00, engine.getLastPrice("AAPL"), 1e-9,
                "AAPL must be clamped to its 90 limit-down");
        assertEquals(100.00, engine.getPreClosePrice("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("IT-04: day rollover cancels resting orders, releases T+1 and freezes preClose")
    void dayRolloverCancelsAndReleases(@TempDir Path tempDir) throws Exception {
        AgentConfig agentConfig = new AgentConfig("H", AgentType.AI, 100_000,
                Map.of(), "test", 1);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("H", 100_000);
        Agent agent = new Agent(agentConfig, new BuyAt90Strategy());
        SimulationMarket market = new SimulationMarket(
                config(List.of(agentConfig), 2), engine, Map.of("H", agent));

        SimulationRunner runner = new SimulationRunner(market);
        runner.run(2, 0, null);

        assertEquals(0, engine.getActiveOrders("H").size(),
                "rollover must cancel every active order");
        assertEquals(0, engine.getAccount("H").getTodayBoughtShares("AAPL"));
        assertEquals(100_000.00, engine.getAccount("H").getTotalCash(), 1e-6);
        assertEquals(100.0, engine.getPreClosePrice("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("IT-05: appending to a CSV with a different header fails without writing")
    void csvSchemaMismatchIsRejected(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("orders.csv");
        String original = "legacy,header\n1,2\n";
        Files.writeString(file, original, StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> new CsvOrderRecorder(file, true));
        assertEquals(original, Files.readString(file, StandardCharsets.UTF_8),
                "a rejected append must not corrupt the file");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static AppConfig config(List<AgentConfig> agents, int ticksPerDay) {
        return config(agents, ticksPerDay, List.of());
    }

    private static AppConfig config(List<AgentConfig> agents, int ticksPerDay,
                                    List<com.trading.config.BlackSwanPlan> plans) {
        return new AppConfig(
                Map.of("AAPL", 100.0, "GOOGL", 50.0),
                Set.of(),
                agents,
                20,
                ticksPerDay,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                plans,
                42,
                Path.of("data-test"),
                null);
    }

    private static void assertHeader(Path file, List<String> expected) throws IOException {
        List<List<String>> rows = readCsv(file);
        assertFalse(rows.isEmpty());
        assertEquals(expected, rows.get(0));
    }

    private static List<List<String>> readCsv(Path file) throws IOException {
        return CsvTestSupport.parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    private static final class ThrowingStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "throw";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            throw new IllegalStateException("boom");
        }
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

    private static final class BuyAt90Strategy implements TradingStrategy {
        @Override
        public String getName() {
            return "buy";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.buy("AAPL", 90.00, 100, "rest and wait");
        }
    }
}
