package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.engine.MatchingEngine;
import com.trading.model.Account;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.Order;
import com.trading.model.OrderStatus;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.RiskControlWrapper;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end behaviour of the simulation loop with A-share rules.
 */
class SimulationRunnerTest {

    @Test
    @DisplayName("a run completes and cash only leaves through transaction fees")
    void cashDecreasesOnlyByFees() throws InterruptedException {
        // Keep the historical 20-tick day for this day-rollover assertion.
        AppConfig config = ConfigLoader.loadDefault().withTicksPerDay(20);
        SimulationMarket market = MarketBootstrap.create(config);

        double cashBefore = totalCash(market);

        SimulationRunner runner = new SimulationRunner(market);
        SimulationReport report = runner.run(40, 0, new SimulationCallback() {
        });

        assertTrue(report.isComplete());
        assertEquals(40, report.getStepsCompleted());
        assertTrue(report.getTradeCount() > 0, "agents should trade at least once");
        assertTrue(report.getVolume() > 0);
        assertTrue(market.getEngine().getTotalFees() > 0, "fees must be charged");

        double cashAfter = totalCash(market);
        assertEquals(cashBefore - market.getEngine().getTotalFees(), cashAfter, 0.01,
                "cash may only leave the system through commission, stamp tax and transfer fee");

        for (Account account : market.getEngine().getAccounts()) {
            assertTrue(account.getAvailableCash() >= -1e-6,
                    account.getTraderId() + " has negative available cash");
            assertTrue(account.getFrozenCash() >= -1e-6,
                    account.getTraderId() + " has negative frozen cash");
            assertTrue(account.getAvailableShares("AAPL") >= 0);
            assertEquals(0, account.getTodayBoughtShares("AAPL"),
                    "a full trading day should have released T+1 shares at the final rollover");
        }

        assertEquals(25, Leaderboard.rank(market).size());
        assertEquals(1, Leaderboard.rank(market).get(0).getRank());
    }

    @Test
    @DisplayName("the day rollover is reported at the configured boundary")
    void dayRolloverIsReported() throws InterruptedException {
        AppConfig config = ConfigLoader.loadDefault().withTicksPerDay(20);
        SimulationMarket market = MarketBootstrap.create(config);

        List<String> rollovers = new ArrayList<>();
        SimulationRunner runner = new SimulationRunner(market);
        runner.run(45, 0, new SimulationCallback() {
            @Override
            public void onDayRollover(int tick, int day, int cancelledOrders) {
                rollovers.add(day + "@" + tick + ":" + cancelledOrders);
            }
        });

        assertEquals(2, rollovers.size(), "ticks 20 and 40 close two trading days");
        assertTrue(rollovers.get(0).startsWith("1@20"));
        assertTrue(rollovers.get(1).startsWith("2@40"));
    }

    @Test
    @DisplayName("the same seed produces the same run")
    void runIsDeterministic() throws InterruptedException {
        AppConfig config = ConfigLoader.loadDefault();

        SimulationMarket first = MarketBootstrap.create(config);
        new SimulationRunner(first).run(20, 0, new SimulationCallback() {
        });

        SimulationMarket second = MarketBootstrap.create(config);
        new SimulationRunner(second).run(20, 0, new SimulationCallback() {
        });

        assertEquals(first.getEngine().getLastPrices(), second.getEngine().getLastPrices());
        assertEquals(first.getEngine().getTradeCount(), second.getEngine().getTradeCount());
    }

    @Test
    @DisplayName("a strategy that always fails cannot break the loop")
    void failingStrategyIsIsolated() throws InterruptedException {
        AppConfig config = ConfigLoader.loadDefault();
        SimulationMarket base = MarketBootstrap.create(config);

        Map<String, TradingStrategy> strategies = new LinkedHashMap<>();
        for (String agentId : base.getAgentIds()) {
            strategies.put(agentId, new TradingStrategy() {
                @Override
                public String getName() {
                    return "broken";
                }

                @Override
                public OrderIntent decide(StrategyContext context) {
                    throw new IllegalStateException("boom");
                }
            });
        }
        SimulationMarket market = new SimulationMarket(
                config, base.getEngine(), strategies, base.getAgentTypes());

        SimulationRunner runner = new SimulationRunner(market);
        SimulationReport report = runner.run(5, 0, new SimulationCallback() {
        });

        assertEquals(5, report.getStepsCompleted());
        assertEquals(0, report.getTradeCount());
    }

    @Test
    @DisplayName("risk-enabled agents are wrapped and still complete a full run")
    void riskWrapperIsWiredIntoTheSimulation(@TempDir Path directory)
            throws IOException, InterruptedException {
        Path configFile = directory.resolve("risk.properties");
        Files.writeString(configFile, """
                stocks=AAPL
                AAPL=100.00
                simulation.steps=30
                simulation.ticks.per.day=100
                simulation.seed=7
                agent.human.count=1
                agent.human.initial.balance=100000.00
                agent.human.trader.kind=STRATEGY
                agent.human.strategies=risk(random)
                agent.ai.count=1
                agent.ai.initial.balance=50000.00
                agent.ai.strategies=risk(momentum)
                agent.initial.shares=AAPL:100
                risk.enabled=true
                risk.max.total.position.percent=50
                risk.max.symbol.position.percent=20
                risk.stop.loss.percent=5
                risk.cooldown.ticks=2
                risk.max.fills.per.window=3
                risk.fill.window.ticks=5
                """, StandardCharsets.UTF_8);

        AppConfig config = ConfigLoader.load(configFile);
        SimulationMarket market = MarketBootstrap.create(config);

        assertInstanceOf(RiskControlWrapper.class, market.getStrategy("Human_1"));
        assertEquals("risk(random)", market.getStrategy("Human_1").getName());
        assertEquals("risk(momentum)", market.getStrategy("AI_1").getName());

        double cashBefore = totalCash(market);
        List<Decision> decisions = new ArrayList<>();

        SimulationRunner runner = new SimulationRunner(market);
        SimulationReport report = runner.run(30, 0, new SimulationCallback() {
            @Override
            public void onTick(int tick, int total, List<Decision> tickDecisions,
                               List<com.trading.model.Trade> trades) {
                decisions.addAll(tickDecisions);
            }
        });

        assertTrue(report.isComplete());
        assertEquals(30, report.getStepsCompleted());
        assertTrue(decisions.stream().anyMatch(decision -> !decision.getIntent().isOrder()
                        && decision.getIntent().getRationale().contains("risk:")),
                "at least one intent should have been stopped by a risk rule");
        assertEquals(cashBefore - market.getEngine().getTotalFees(), totalCash(market), 0.01);
    }

    @Test
    @DisplayName("history limit grows to the longest configured strategy window")
    void historyLimitCoversStrategyWindows(@TempDir Path directory) throws IOException {
        Path configFile = directory.resolve("windows.properties");
        Files.writeString(configFile, """
                stocks=AAPL
                AAPL=100.00
                simulation.steps=5
                agent.human.count=1
                agent.human.initial.balance=100000.00
                agent.human.strategies=mean-reversion
                agent.ai.count=1
                agent.ai.initial.balance=100000.00
                agent.ai.strategies=rsi
                strategy.mean.reversion.window=12
                strategy.rsi.period=20
                """, StandardCharsets.UTF_8);

        AppConfig config = ConfigLoader.load(configFile);

        assertEquals(21, SimulationConfig.from(config).getHistoryLimit());
        // The bundled pool includes RSI with period 14, so 15 prices are kept.
        assertEquals(15,
                SimulationConfig.from(ConfigLoader.loadDefault()).getHistoryLimit(),
                "the default pool keeps the RSI window plus one");
    }

    @Test
    @DisplayName("a strategy can request a cancel before deciding")
    void strategyCanRequestCancelBeforeDecision() {
        AgentConfig agentConfig = new AgentConfig("A", AgentType.AI, 100_000,
                Map.of(), "test", 1, false);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);

        TradingStrategy strategy = new TradingStrategy() {
            @Override
            public String getName() {
                return "cancel-on-two";
            }

            @Override
            public OrderIntent decide(StrategyContext context) {
                return OrderIntent.buy("AAPL", 90.00, 100, "test");
            }

            @Override
            public boolean shouldCancelOwnOrders(int tick) {
                return tick >= 2;
            }
        };
        Agent agent = new Agent(agentConfig, strategy);

        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0),
                Set.of(),
                List.of(agentConfig),
                10,
                100,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                List.of(),
                42,
                Path.of("data-test"),
                null);

        SimulationMarket market = new SimulationMarket(config, engine,
                Map.of("A", agent));
        SimulationRunner runner = new SimulationRunner(market);

        runner.tick(1);
        Order first = engine.getActiveOrders("A").get(0);

        runner.tick(2);

        assertEquals(OrderStatus.CANCELLED, first.getStatus());
        assertEquals(1, engine.getActiveOrders("A").size());
        assertTrue(engine.getActiveOrders("A").get(0).getId() > first.getId());
    }

    private static double totalCash(SimulationMarket market) {
        double total = 0.0;
        for (Account account : market.getEngine().getAccounts()) {
            total += account.getAvailableCash() + account.getFrozenCash();
        }
        return total;
    }
}
