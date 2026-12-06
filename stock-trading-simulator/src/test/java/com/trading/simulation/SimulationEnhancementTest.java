package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.BlackSwanPlan;
import com.trading.engine.MatchingEngine;
import com.trading.engine.PriceShockResult;
import com.trading.engine.TradingException;
import com.trading.event.MarketEvent;
import com.trading.event.MarketEventType;
import com.trading.model.Account;
import com.trading.model.AgentType;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.OrderStatus;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.strategy.LlmSnapshotOptions;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Iteration 2: agent decision intervals, cancel-before-decide, black-swan /
 * macro shocks and the token-limited strategy context.
 */
class SimulationEnhancementTest {

    private static final String AGENT = "A";
    private static final double PRICE = 100.0;

    @Test
    @DisplayName("an agent only calls its strategy on its own decision ticks")
    void decisionIntervalSkipsTicks() throws InterruptedException {
        AgentConfig agentConfig = agentConfig(3);
        RecordingStrategy strategy = new RecordingStrategy(null);
        MatchingEngine engine = engine();
        Agent agent = new Agent(agentConfig, strategy);
        SimulationMarket market = market(config(agentConfig, 20, false, null), engine, agent);

        SimulationReport report = new SimulationRunner(market).run(
                7, 0, new SimulationCallback() {
                });

        assertEquals(List.of(3, 6), strategy.evaluatedTicks);
        assertEquals(6, agent.getLastDecideTick());
        assertEquals(7, report.getStepsCompleted());
    }

    @Test
    @DisplayName("a skipped decision does not cancel an already resting order")
    void skippedDecisionKeepsRestingOrder() throws InterruptedException {
        AgentConfig agentConfig = agentConfig(3);
        RecordingStrategy strategy = new RecordingStrategy(
                OrderIntent.buy("AAPL", 90.00, 100, "rest and wait"));
        MatchingEngine engine = engine();
        Agent agent = new Agent(agentConfig, strategy);
        SimulationMarket market = market(config(agentConfig, 20, false, null), engine, agent);

        new SimulationRunner(market).run(5, 0, new SimulationCallback() {
        });

        assertEquals(List.of(3), strategy.evaluatedTicks);
        assertEquals(100, engine.getOpenQuantity("AAPL", Side.BUY));
        assertEquals(1, engine.getActiveOrders(AGENT).size());
    }

    @Test
    @DisplayName("cancel-before-decide cancels the old order and submits the replacement")
    void cancelBeforeDecideRepricesOwnOrders() {
        AgentConfig agentConfig = agentConfig(1);
        RecordingStrategy strategy = new RecordingStrategy(
                OrderIntent.buy("AAPL", 90.00, 100, "reprice"));
        MatchingEngine engine = engine();
        Agent agent = new Agent(agentConfig, strategy, true);
        SimulationMarket market = market(config(agentConfig, 20, false, null), engine, agent);
        SimulationRunner runner = new SimulationRunner(market);

        runner.tick(1);
        Order first = engine.getActiveOrders(AGENT).get(0);

        runner.tick(2);

        assertEquals(OrderStatus.CANCELLED, first.getStatus());
        List<Order> active = engine.getActiveOrders(AGENT);
        assertEquals(1, active.size());
        assertFalse(active.get(0).getId() == first.getId());
        assertEquals(OrderStatus.NEW, active.get(0).getStatus());
    }

    @Test
    @DisplayName("StrategyContext exposes the agent's own active order ids")
    void contextExposesOwnActiveOrderIds() throws InterruptedException {
        AgentConfig agentConfig = agentConfig(1);
        MatchingEngine engine = engine();
        Order resting = engine.submitLimitOrder(AGENT, "AAPL", Side.BUY, 90.00, 100);

        CapturingStrategy strategy = new CapturingStrategy();
        Agent agent = new Agent(agentConfig, strategy);
        SimulationMarket market = market(config(agentConfig, 20, false, null), engine, agent);

        new SimulationRunner(market).run(1, 0, new SimulationCallback() {
        });

        assertEquals(List.of(resting.getId()), strategy.activeOrderIds);
    }

    @Test
    @DisplayName("a price shock moves lastPrice but never preClose or the daily band")
    void priceShockKeepsOrderBook() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 200.0));
        engine.addAccount(AGENT, 100_000);
        engine.submitLimitOrder(AGENT, "AAPL", Side.BUY, 90.00, 100);

        List<PriceShockResult> results = engine.applyPriceShock("AAPL", -20.0);

        assertEquals(90.00, engine.getLastPrice("AAPL"), 1e-9,
                "shock must be clamped to limit-down");
        assertEquals(100.00, engine.getPreClosePrice("AAPL"), 1e-9,
                "preClose must stay fixed for the trading day");
        assertTrue(results.get(0).isClamped());
        assertEquals(100, engine.getOpenQuantity("AAPL", Side.BUY),
                "resting orders must survive the shock");
        PriceBand band = engine.getPriceBand("AAPL");
        assertEquals(90.00, band.getLimitDown(), 1e-9);
        assertEquals(110.00, band.getLimitUp(), 1e-9);

        engine.applyPriceShock(null, 10.0);
        assertEquals(99.00, engine.getLastPrice("AAPL"), 1e-9);
        assertEquals(220.00, engine.getLastPrice("GOOGL"), 1e-9);
    }

    @Test
    @DisplayName("shock clamping reaches limit-up/down and normal limit validation still applies")
    void priceShockClampsToDailyLimit() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));

        PriceShockResult down = engine.applyPriceShock("AAPL", -30.0).get(0);
        assertTrue(down.isClamped());
        assertEquals(90.00, down.getNewPrice(), 1e-9);
        assertEquals(-10.00, down.getAppliedPercent(), 1e-9);
        assertEquals(100.00, engine.getPreClosePrice("AAPL"), 1e-9);

        PriceShockResult up = engine.applyPriceShock("AAPL", 50.0).get(0);
        assertTrue(up.isClamped());
        assertEquals(110.00, up.getNewPrice(), 1e-9);
        assertEquals(110.00, engine.getLastPrice("AAPL"), 1e-9);
        assertEquals(100.00, engine.getPreClosePrice("AAPL"), 1e-9);
        assertEquals(10.00, up.getAppliedPercent(), 1e-9,
                "appliedPercent is measured against preClose, not the previous lastPrice");

        // Last price is now 110 but preClose is still 100: a -20% shock must
        // clamp to 90 and report -10% (the daily limit), not -18.18%.
        PriceShockResult downAgain = engine.applyPriceShock("AAPL", -20.0).get(0);
        assertEquals(90.00, downAgain.getNewPrice(), 1e-9);
        assertEquals(-10.00, downAgain.getAppliedPercent(), 1e-9);

        engine.addAccount("B", 20_000);
        TradingException below = assertThrows(TradingException.class,
                () -> engine.submitLimitOrder("B", "AAPL", Side.BUY, 89.99, 100));
        assertEquals(TradingException.Reason.PRICE_LIMIT_EXCEEDED, below.getReason());
        Order atLimitUp = engine.submitLimitOrder("B", "AAPL", Side.BUY, 110.00, 100);
        assertEquals(OrderStatus.NEW, atLimitUp.getStatus());
    }

    @Test
    @DisplayName("the market broadcasts black-swan and macro-shock events")
    void marketBroadcastsEvents() {
        AgentConfig agentConfig = agentConfig(1);
        MatchingEngine engine = engine();
        Agent agent = new Agent(agentConfig, new RecordingStrategy(null));
        SimulationMarket market = market(config(agentConfig, 20, false, null), engine, agent);

        List<MarketEvent> events = new ArrayList<>();
        market.addEventListener(events::add);
        market.setCurrentTick(7);

        MarketEvent blackSwan = market.triggerBlackSwan("AAPL", -10.0);
        assertEquals(7, blackSwan.getTick());
        assertEquals(MarketEventType.BLACK_SWAN, blackSwan.getType());
        assertEquals("AAPL", blackSwan.getSymbol());
        assertEquals(-10.0, blackSwan.getChangePercent(), 1e-9);
        assertEquals(90.00, engine.getLastPrice("AAPL"), 1e-9);

        MarketEvent macro = market.applyMacroShock(5.0);
        assertEquals(MarketEventType.MACRO_SHOCK, macro.getType());
        assertEquals("AAPL", macro.getSymbol());
        assertEquals(94.50, engine.getLastPrice("AAPL"), 1e-9);
        assertEquals(2, events.size());
    }

    @Test
    @DisplayName("market-wide events are emitted one row per affected symbol")
    void marketEventsArePerSymbol() {
        AgentConfig agentConfig = agentConfig(1);
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0, "GOOGL", 100.0, "TSLA", 100.0));
        engine.addAccount(AGENT, 100_000);
        Agent agent = new Agent(agentConfig, new RecordingStrategy(null));

        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0, "GOOGL", 100.0, "TSLA", 100.0),
                Set.of(),
                List.of(agentConfig),
                100,
                20,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                List.of(),
                42,
                Path.of("data-test"),
                null);
        SimulationMarket market = market(config, engine, agent);

        List<MarketEvent> events = new ArrayList<>();
        market.addEventListener(events::add);

        market.triggerBlackSwan(null, -10.0);

        assertEquals(3, events.size());
        assertEquals(Set.of("AAPL", "GOOGL", "TSLA"),
                events.stream().map(MarketEvent::getSymbol)
                        .collect(java.util.stream.Collectors.toSet()));
        for (MarketEvent event : events) {
            assertEquals(-10.0, event.getRequestedPercent(), 1e-9);
            assertEquals(-10.0, event.getAppliedPercent(), 1e-9);
        }
    }

    @Test
    @DisplayName("a configured black-swan tick fires automatically before decisions")
    void scheduledBlackSwanFires() throws InterruptedException {
        AgentConfig agentConfig = agentConfig(1);
        BlackSwanPlan plan = new BlackSwanPlan(3, null, -10.0);
        MatchingEngine engine = engine();
        Agent agent = new Agent(agentConfig, new RecordingStrategy(null));
        SimulationMarket market = market(config(agentConfig, 20, false, plan), engine, agent);

        List<MarketEvent> events = new ArrayList<>();
        market.addEventListener(events::add);

        new SimulationRunner(market).run(3, 0, new SimulationCallback() {
        });

        assertEquals(1, events.size());
        assertEquals(3, events.get(0).getTick());
        assertEquals(MarketEventType.BLACK_SWAN, events.get(0).getType());
        assertEquals("AAPL", events.get(0).getSymbol());
        assertEquals(90.00, engine.getLastPrice("AAPL"), 1e-9);
    }

    @Test
    @DisplayName("the LLM snapshot covers every symbol with compact quotes and no full book")
    void llmSnapshotIsCompact() {
        Account account = new Account(AGENT, 100_000);
        account.addShares("AAPL", 100);

        Map<String, Double> prices = new LinkedHashMap<>();
        prices.put("AAPL", 100.0);
        prices.put("GOOGL", 200.0);
        prices.put("TSLA", 300.0);

        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        depths.put("AAPL", depth("AAPL", 100.0));
        depths.put("GOOGL", depth("GOOGL", 200.0));
        depths.put("TSLA", depth("TSLA", 300.0));

        Map<String, PriceBand> bands = new LinkedHashMap<>();
        for (String symbol : prices.keySet()) {
            bands.put(symbol, new PriceBand(symbol, prices.get(symbol), false));
        }

        Map<String, List<Double>> history = new LinkedHashMap<>();
        history.put("AAPL", List.of(96.0, 97.0, 98.0, 99.0, 100.0, 101.0, 102.0, 103.0));
        history.put("GOOGL", List.of(200.0));
        history.put("TSLA", List.of(300.0));

        StrategyContext context = new StrategyContext(
                AGENT, account, prices, depths, bands, history,
                List.of(11L, 22L), Set.of("TSLA"),
                FeeSchedule.ZERO, 2.0, LlmSnapshotOptions.FULL, 5);

        assertEquals(List.of(11L, 22L), context.getActiveOrderIds());
        assertEquals(Set.of("TSLA"), context.getActiveOrderSymbols());
        assertEquals(3, context.getLastPrices().size());
        assertEquals(3, context.getDepth("AAPL").getBids().size());
        assertEquals(8, context.getPriceHistory().get("AAPL").size());

        Map<String, Object> snapshot = context.toLlmSnapshot();
        assertFalse(snapshot.containsKey("target"));
        assertFalse(snapshot.containsKey("depths"));
        assertFalse(snapshot.containsKey("priceHistory"));
        assertFalse(snapshot.containsKey("GOOGL"));
        assertEquals("ALL", snapshot.get("scope"));

        @SuppressWarnings("unchecked")
        Map<String, Object> market = (Map<String, Object>) snapshot.get("market");
        assertEquals(3, market.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> aapl = (Map<String, Object>) market.get("AAPL");
        assertEquals(100.0, (Double) aapl.get("last"), 1e-9);
        assertEquals(5, ((List<?>) aapl.get("recentPrices")).size());
        assertFalse(aapl.containsKey("bids"));
        assertFalse(aapl.containsKey("asks"));
        assertEquals(List.of(11L, 22L), snapshot.get("activeOrderIds"));
        assertTrue(snapshot.size() <= 14, "snapshot must stay small: " + snapshot.size());
    }

    @Test
    @DisplayName("compact mode keeps held, active and top-gainer symbols only")
    void compactSnapshotFiltersSymbols() {
        Account account = new Account(AGENT, 100_000);
        account.addShares("AAPL", 100);

        Map<String, Double> prices = new LinkedHashMap<>();
        prices.put("AAPL", 100.0);
        prices.put("GOOGL", 200.0);
        prices.put("TSLA", 300.0);

        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        depths.put("AAPL", depth("AAPL", 100.0));
        depths.put("GOOGL", depth("GOOGL", 200.0));
        depths.put("TSLA", depth("TSLA", 300.0));

        Map<String, PriceBand> bands = new LinkedHashMap<>();
        bands.put("AAPL", new PriceBand("AAPL", 100.0, false));
        bands.put("GOOGL", new PriceBand("GOOGL", 200.0, false));
        bands.put("TSLA", new PriceBand("TSLA", 290.0, false)); // +3.45%, top gainer

        Map<String, List<Double>> history = new LinkedHashMap<>();
        history.put("AAPL", List.of(100.0));
        history.put("GOOGL", List.of(200.0));
        history.put("TSLA", List.of(300.0));

        StrategyContext context = new StrategyContext(
                AGENT, account, prices, depths, bands, history,
                List.of(), Set.of(),
                FeeSchedule.ZERO, 2.0, new LlmSnapshotOptions(true, 1), 5);

        @SuppressWarnings("unchecked")
        Map<String, Object> market =
                (Map<String, Object>) context.toLlmSnapshot().get("market");

        assertEquals("FILTERED", context.toLlmSnapshot().get("scope"));
        assertEquals(2, market.size(), "held AAPL + top gainer TSLA; GOOGL filtered out");
        assertTrue(market.containsKey("AAPL"));
        assertTrue(market.containsKey("TSLA"));
        assertFalse(market.containsKey("GOOGL"));
    }

    @Test
    @DisplayName("a strategy may submit multiple symbols in one decision")
    void strategyCanTradeMultipleSymbolsInOneDecision() {
        AgentConfig agentConfig = agentConfig(1);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 100.0));
        engine.addAccount(AGENT, 100_000);

        Agent agent = new Agent(agentConfig, new MultiSymbolStrategy());
        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0, "GOOGL", 100.0),
                Set.of(),
                List.of(agentConfig),
                100,
                20,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                List.of(),
                42,
                Path.of("data-test"),
                null);

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put(agent.getId(), agent);
        SimulationMarket market = new SimulationMarket(config, engine, agents);

        List<Decision> decisions = new SimulationRunner(market).tick(1);

        assertEquals(2, decisions.size());
        assertEquals(2, engine.getActiveOrders(AGENT).size());
        assertEquals(Set.of("AAPL", "GOOGL"),
                engine.getActiveOrders(AGENT).stream().map(Order::getSymbol)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    @DisplayName("two agents can use different cancel-before-decide flags")
    void cancelFlagIsPerAgent() {
        AgentConfig cancelling = new AgentConfig(
                "A", AgentType.AI, 100_000, Map.of(), "test", 1, true);
        AgentConfig keeping = new AgentConfig(
                "B", AgentType.AI, 100_000, Map.of(), "test", 1, false);

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        engine.addAccount("B", 100_000);

        Agent agentA = new Agent(cancelling, new RecordingStrategy(
                OrderIntent.buy("AAPL", 90.00, 100, "A")));
        Agent agentB = new Agent(keeping, new RecordingStrategy(
                OrderIntent.buy("AAPL", 90.00, 100, "B")));

        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0),
                Set.of(),
                List.of(cancelling, keeping),
                100,
                20,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                false,
                List.of(),
                42,
                Path.of("data-test"),
                null);

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put(agentA.getId(), agentA);
        agents.put(agentB.getId(), agentB);
        SimulationMarket market = new SimulationMarket(config, engine, agents);
        SimulationRunner runner = new SimulationRunner(market);

        runner.tick(1);
        Order firstA = engine.getActiveOrders("A").get(0);
        Order firstB = engine.getActiveOrders("B").get(0);

        runner.tick(2);

        assertEquals(OrderStatus.CANCELLED, firstA.getStatus());
        assertEquals(OrderStatus.NEW, firstB.getStatus());
        assertEquals(1, engine.getActiveOrders("A").size(),
                "cancelling agent should keep only the replacement order");
        assertEquals(2, engine.getActiveOrders("B").size(),
                "keeping agent should retain both resting orders");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static MatchingEngine engine() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", PRICE));
        engine.addAccount(AGENT, 100_000);
        return engine;
    }

    private static AgentConfig agentConfig(int interval) {
        // Iteration 7: HUMAN defaults to MANUAL and is skipped by the runner.
        // These tests exercise automatic decision timing, so use an AI desk.
        return new AgentConfig(AGENT, AgentType.AI, 100_000,
                Map.of(), "test", interval);
    }

    private static AppConfig config(AgentConfig agentConfig, int ticksPerDay,
                                    boolean cancelBeforeDecide, BlackSwanPlan plan) {
        List<BlackSwanPlan> plans = plan == null ? List.of() : List.of(plan);
        return new AppConfig(
                Map.of("AAPL", PRICE),
                Set.of(),
                List.of(agentConfig),
                100,
                ticksPerDay,
                0,
                1.0,
                2.0,
                FeeSchedule.ZERO,
                cancelBeforeDecide,
                plans,
                42,
                Path.of("data-test"),
                null);
    }

    private static SimulationMarket market(AppConfig config, MatchingEngine engine, Agent agent) {
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put(agent.getId(), agent);
        return new SimulationMarket(config, engine, agents);
    }

    private static MarketDepth depth(String symbol, double price) {
        List<DepthLevel> bids = List.of(
                new DepthLevel(price - 0.01, 100, 1),
                new DepthLevel(price - 0.02, 200, 2),
                new DepthLevel(price - 0.03, 300, 3));
        List<DepthLevel> asks = List.of(
                new DepthLevel(price + 0.01, 100, 1),
                new DepthLevel(price + 0.02, 200, 2),
                new DepthLevel(price + 0.03, 300, 3));
        return new MarketDepth(symbol, price, bids, asks);
    }

    private static final class RecordingStrategy implements TradingStrategy {

        private final List<Integer> evaluatedTicks = new ArrayList<>();
        private final OrderIntent intent;

        private RecordingStrategy(OrderIntent intent) {
            this.intent = intent;
        }

        @Override
        public String getName() {
            return "recording";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            evaluatedTicks.add(context.getTick());
            return intent == null ? OrderIntent.hold("record") : intent;
        }
    }

    private static final class CapturingStrategy implements TradingStrategy {

        private List<Long> activeOrderIds = List.of();

        @Override
        public String getName() {
            return "capturing";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            activeOrderIds = context.getActiveOrderIds();
            return OrderIntent.hold("capture");
        }
    }

    private static final class MultiSymbolStrategy implements TradingStrategy {

        @Override
        public String getName() {
            return "multi-symbol";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.hold("handled by decideAll");
        }

        @Override
        public List<OrderIntent> decideAll(StrategyContext context) {
            return List.of(
                    OrderIntent.buy("AAPL", 90.00, 100, "portfolio A"),
                    OrderIntent.buy("GOOGL", 90.00, 100, "portfolio B"));
        }
    }
}
