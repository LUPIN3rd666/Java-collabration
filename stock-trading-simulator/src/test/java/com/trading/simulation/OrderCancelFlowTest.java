package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
import com.trading.model.Order;
import com.trading.model.OrderStatus;
import com.trading.model.Side;
import com.trading.model.TraderKind;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The runner dispatches a CANCEL intent through the engine's ownership check,
 * exactly like a manual cancel.
 */
class OrderCancelFlowTest {

    @Test
    @DisplayName("an agent can cancel its own resting order")
    void cancelsOwnRestingOrder() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        Order resting = engine.submitLimitOrder("A", "AAPL", Side.BUY, 90.00, 100);

        AgentConfig config = agentConfig("A");
        Agent agent = new Agent(config, new CancelStrategy(resting.getId()));
        SimulationMarket market = market(engine, agent, config);

        List<Decision> decisions = new SimulationRunner(market).tick(1);

        assertTrue(decisions.get(0).isAccepted());
        assertEquals(OrderStatus.CANCELLED, resting.getStatus());
        assertEquals(0, engine.getActiveOrders("A").size());
    }

    @Test
    @DisplayName("cancelling another trader's order is rejected and leaves it resting")
    void cannotCancelForeignOrder() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        engine.addAccount("B", 100_000);
        Order foreign = engine.submitLimitOrder("B", "AAPL", Side.BUY, 90.00, 100);

        AgentConfig config = agentConfig("A");
        Agent agent = new Agent(config, new CancelStrategy(foreign.getId()));

        AgentConfig bConfig = agentConfig("B");
        Agent bAgent = new Agent(bConfig, new com.trading.strategy.HoldStrategy());
        SimulationMarket market = market(engine, Map.of("A", agent, "B", bAgent),
                List.of(config, bConfig));

        List<Decision> decisions = new SimulationRunner(market).tick(1);
        Decision aDecision = decisions.stream()
                .filter(decision -> decision.getAgentId().equals("A"))
                .findFirst().orElseThrow();

        assertFalse(aDecision.isAccepted());
        assertTrue(aDecision.getDetail().contains("ORDER_NOT_OWNED"));
        assertEquals(1, engine.getActiveOrders("B").size());
        assertEquals(OrderStatus.NEW, foreign.getStatus());
    }

    private static AgentConfig agentConfig(String id) {
        return new AgentConfig(id, AgentType.AI, 100_000, Map.of(), "test", 1, false,
                com.trading.config.RiskControlConfig.disabled());
    }

    private static SimulationMarket market(MatchingEngine engine, Agent agent,
                                           AgentConfig agentConfig) {
        return market(engine, Map.of(agent.getId(), agent), List.of(agentConfig));
    }

    private static SimulationMarket market(MatchingEngine engine, Map<String, Agent> agents,
                                           List<AgentConfig> agentConfigs) {
        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(), agentConfigs,
                10, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        return new SimulationMarket(config, engine, agents);
    }

    private static final class CancelStrategy implements TradingStrategy {

        private final long orderId;

        private CancelStrategy(long orderId) {
            this.orderId = orderId;
        }

        @Override
        public String getName() {
            return "cancel-once";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.cancel(orderId, "clean up");
        }
    }
}
