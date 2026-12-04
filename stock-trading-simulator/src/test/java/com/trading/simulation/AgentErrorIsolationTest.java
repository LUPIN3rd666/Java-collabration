package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.engine.MatchingEngine;
import com.trading.model.AgentType;
import com.trading.model.FeeSchedule;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exception isolation, error counters and the HALTED transition.
 */
class AgentErrorIsolationTest {

    private static final String FAIL = "FAIL";
    private static final String OK = "OK";

    @Test
    @DisplayName("three consecutive failures halt the agent; the other agent keeps trading")
    void haltsAfterThreeFailuresAndKeepsOtherAgentsTrading() {
        FailingStrategy failingStrategy = new FailingStrategy();
        BuyOnceStrategy otherStrategy = new BuyOnceStrategy();
        Agent failing = new Agent(agentConfig(FAIL, 3), failingStrategy);
        Agent other = new Agent(agentConfig(OK, 3), otherStrategy);

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount(FAIL, 100_000.0);
        engine.addAccount(OK, 100_000.0);

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put(FAIL, failing);
        agents.put(OK, other);
        SimulationMarket market = new SimulationMarket(
                appConfig(List.of(failing.getConfig(), other.getConfig())), engine, agents);

        List<AgentErrorEvent> errors = new ArrayList<>();
        SimulationRunner runner = new SimulationRunner(market, errors::add, null);

        for (int tick = 1; tick <= 3; tick++) {
            runner.tick(tick);
        }

        assertEquals(Agent.Status.HALTED, failing.getStatus());
        assertTrue(failing.isHalted());
        assertEquals(3, failing.getTotalErrors());
        assertEquals(3, failing.getConsecutiveErrors());
        assertTrue(failing.getHaltReason().contains("tick 3"), failing.getHaltReason());
        assertTrue(failing.getHaltReason().contains("boom-3"), failing.getHaltReason());

        assertEquals(3, errors.size(), "one error event per failing tick");
        assertEquals(List.of(1, 2, 3), errors.stream().map(AgentErrorEvent::getTick).toList());
        assertFalse(errors.get(0).isHalted());
        assertFalse(errors.get(1).isHalted());
        assertTrue(errors.get(2).isHalted());

        assertEquals(1, engine.getActiveOrders(OK).size(),
                "the healthy agent should still have its order");
        assertTrue(engine.getActiveOrders(FAIL).isEmpty());
        assertEquals(3, otherStrategy.getCalls());

        List<Decision> fourthTick = runner.tick(4);
        Decision failingDecision = decisionOf(fourthTick, FAIL);
        assertTrue(failingDecision.isSkipped());
        assertTrue(failingDecision.getDetail().contains("HALTED"),
                failingDecision.getDetail());

        assertEquals(3, failing.getTotalErrors(), "HALTED agents must not log again");
        assertEquals(3, errors.size());
        assertEquals(4, otherStrategy.getCalls(),
                "the healthy agent must still decide after the other one halted");
    }

    @Test
    @DisplayName("a successful decision resets the consecutive-error counter")
    void successResetsConsecutiveErrors() {
        FlakyStrategy strategy = new FlakyStrategy();
        Agent agent = new Agent(agentConfig("A", 3), strategy);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000.0);

        SimulationMarket market = new SimulationMarket(
                appConfig(List.of(agent.getConfig())), engine, Map.of("A", agent));

        List<AgentErrorEvent> errors = new ArrayList<>();
        SimulationRunner runner = new SimulationRunner(market, errors::add, null);

        for (int tick = 1; tick <= 4; tick++) {
            runner.tick(tick);
        }

        assertEquals(3, agent.getTotalErrors());
        assertEquals(1, agent.getConsecutiveErrors());
        assertEquals(Agent.Status.NORMAL, agent.getStatus());
        assertNull(agent.getHaltReason());
        assertEquals(3, errors.size());
        assertEquals(List.of(1, 2, 4), errors.stream().map(AgentErrorEvent::getTick).toList());
    }

    private static Decision decisionOf(List<Decision> decisions, String agentId) {
        return decisions.stream()
                .filter(decision -> decision.getAgentId().equals(agentId))
                .findFirst()
                .orElseThrow();
    }

    private static AgentConfig agentConfig(String id, int maxConsecutiveErrors) {
        return new AgentConfig(id, AgentType.AI, 100_000.0, Map.of(),
                "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), Map.of(), Map.of(), maxConsecutiveErrors);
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

    private static final class FailingStrategy implements TradingStrategy {
        private int calls;

        @Override
        public String getName() {
            return "failing";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            calls++;
            throw new IllegalStateException("boom-" + calls);
        }
    }

    private static final class BuyOnceStrategy implements TradingStrategy {
        private int calls;

        @Override
        public String getName() {
            return "buy-once";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            calls++;
            if (calls == 1) {
                return OrderIntent.buy("AAPL", 100.00, 100, "buy once");
            }
            return OrderIntent.hold("done");
        }

        int getCalls() {
            return calls;
        }
    }

    private static final class FlakyStrategy implements TradingStrategy {
        private int calls;

        @Override
        public String getName() {
            return "flaky";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            calls++;
            if (calls == 3) {
                return OrderIntent.hold("recovered");
            }
            throw new IllegalStateException("flaky-" + calls);
        }
    }
}
