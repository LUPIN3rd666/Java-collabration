package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pause/continue semantics of the simulation clock.
 */
class SimulationPauseTest {

    @Test
    @DisplayName("a paused runner does not advance ticks and resumes on demand")
    void pauseHoldsTheClock() throws Exception {
        AgentConfig agentConfig = new AgentConfig("A", AgentType.AI, 100_000,
                Map.of(), "test", 1, false);
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));
        engine.addAccount("A", 100_000);
        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("A", new Agent(agentConfig, new NoopStrategy()));
        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(), List.of(agentConfig),
                5, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        SimulationMarket market = new SimulationMarket(config, engine, agents);
        SimulationRunner runner = new SimulationRunner(market);

        AtomicBoolean paused = new AtomicBoolean(true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Thread thread = new Thread(() -> {
            try {
                runner.run(5, 0, null, cancelled::get, paused::get);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        thread.start();
        Thread.sleep(150);
        assertEquals(0, market.getCurrentTick(), "paused clock must not tick");

        paused.set(false);
        thread.join(3_000);
        assertFalse(thread.isAlive(), "runner resumed and finished");
        assertEquals(5, market.getCurrentTick());
    }

    private static final class NoopStrategy implements TradingStrategy {
        @Override
        public String getName() {
            return "noop";
        }

        @Override
        public OrderIntent decide(StrategyContext context) {
            return OrderIntent.hold("noop");
        }
    }
}
