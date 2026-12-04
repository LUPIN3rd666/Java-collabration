package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.engine.MatchingEngine;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.Side;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A new runner or a new run must not inherit equity, trade, closed-trade or
 * HALTED/error state from the previous run.
 */
class SimulationRunIsolationTest {

    @Test
    @DisplayName("constructing a runner clears engine history and agent runtime state")
    void constructorResetsState() {
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), FeeSchedule.ZERO);
        engine.addAccount("seller", 100_000.0);
        engine.addAccount("buyer", 100_000.0);
        engine.endowShares("seller", "AAPL", 100, 100.0);
        engine.submitLimitOrder("seller", "AAPL", Side.SELL, 100.00, 100);
        engine.submitLimitOrder("buyer", "AAPL", Side.BUY, 100.00, 100);
        assertEquals(1, engine.getTradeCount());
        assertEquals(1, engine.getClosedTrades().size());

        AgentConfig sellerConfig = agentConfig("seller");
        AgentConfig buyerConfig = agentConfig("buyer");
        Agent seller = new Agent(sellerConfig, new HoldStrategy());
        Agent buyer = new Agent(buyerConfig, new HoldStrategy());
        seller.recordEquity(1, 123.0);
        seller.recordDecisionFailure(1, "IllegalStateException", "boom");
        assertEquals(1, seller.getTotalErrors());

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("seller", seller);
        agents.put("buyer", buyer);
        SimulationMarket market = new SimulationMarket(
                appConfig(List.of(sellerConfig, buyerConfig)), engine, agents);

        new SimulationRunner(market);

        assertEquals(0, engine.getTradeCount());
        assertTrue(engine.getClosedTrades().isEmpty());
        assertEquals(Agent.Status.NORMAL, seller.getStatus());
        assertEquals(0, seller.getTotalErrors());
        assertEquals(0, seller.getConsecutiveErrors());
        assertNull(seller.getHaltReason());
        assertEquals(0, seller.getLastDecideTick());
        assertTrue(seller.getEquityHistory().isEmpty());
    }

    @Test
    @DisplayName("the second run starts with empty histories, not cumulative counts")
    void secondRunResetsHistories() throws Exception {
        MatchingEngine engine = new MatchingEngine(
                Map.of("AAPL", 100.0), Set.of(), FeeSchedule.ZERO);
        engine.addAccount("seller", 100_000.0);
        engine.addAccount("buyer", 100_000.0);
        engine.endowShares("seller", "AAPL", 200, 100.0);

        AgentConfig sellerConfig = agentConfig("seller");
        AgentConfig buyerConfig = agentConfig("buyer");
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("seller", new Agent(sellerConfig, new SellStrategy()));
        agents.put("buyer", new Agent(buyerConfig, new BuyStrategy()));
        SimulationMarket market = new SimulationMarket(
                appConfig(List.of(sellerConfig, buyerConfig)), engine, agents);

        SimulationRunner runner = new SimulationRunner(market);

        SimulationReport first = runner.run(1, 0, null);
        assertEquals(1, first.getTradeCount());
        assertEquals(1, engine.getTradeCount());

        SimulationReport second = runner.run(1, 0, null);
        assertEquals(1, second.getTradeCount(),
                "the second run must not include the first run's trade");
        assertEquals(1, engine.getTradeCount());
        assertEquals(1, engine.getClosedTrades().size());
        for (Agent agent : agents.values()) {
            assertEquals(1, agent.getEquityHistory().size());
        }
    }

    private static AgentConfig agentConfig(String id) {
        return new AgentConfig(id, AgentType.AI, 100_000.0, Map.of(),
                "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults());
    }

    private static AppConfig appConfig(List<AgentConfig> agents) {
        return new AppConfig(
                Map.of("AAPL", 100.0),
                Set.of(),
                agents,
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

    private static final class SellStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "sell";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.sell("AAPL", 100.00, 100, "sell");
        }
    }

    private static final class BuyStrategy implements TradingStrategy {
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
