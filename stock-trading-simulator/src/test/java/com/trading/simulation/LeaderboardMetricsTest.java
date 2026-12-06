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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Leaderboard rows carry metrics from the equity history and HALTED state from
 * the runtime agent.
 */
class LeaderboardMetricsTest {

    @Test
    @DisplayName("HALTED agent stays in the ranking with its error counters and metrics")
    void haltedAgentAppearsWithMetrics() {
        AgentConfig haltedConfig = new AgentConfig("A", AgentType.AI, 10_000.0, Map.of(),
                "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), Map.of(), Map.of(), 2);
        AgentConfig normalConfig = new AgentConfig("B", AgentType.HUMAN, 10_000.0, Map.of(),
                "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), Map.of(), Map.of(), 3);

        Agent halted = new Agent(haltedConfig, new HoldStrategy());
        Agent normal = new Agent(normalConfig, new HoldStrategy());
        halted.recordEquity(1, 1_000);
        halted.recordEquity(2, 900);
        halted.recordEquity(3, 1_100);
        normal.recordEquity(1, 10_000);
        normal.recordEquity(2, 10_000);
        normal.recordEquity(3, 10_000);
        halted.recordDecisionFailure(1, "E", "boom");
        halted.recordDecisionFailure(2, "E", "boom");

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0),
                Set.of(), FeeSchedule.ZERO);
        engine.addAccount("A", 10_000.0);
        engine.addAccount("B", 10_000.0);

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("A", halted);
        agents.put("B", normal);
        AppConfig config = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(),
                List.of(haltedConfig, normalConfig),
                10, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        SimulationMarket market = new SimulationMarket(config, engine, agents);

        List<LeaderboardRow> rows = Leaderboard.rank(market);
        LeaderboardRow rowA = rowOf(rows, "A");
        LeaderboardRow rowB = rowOf(rows, "B");

        assertEquals(Agent.Status.HALTED, rowA.getAgentStatus());
        assertEquals(2, rowA.getTotalErrors());
        assertEquals(2, rowA.getConsecutiveErrors());
        assertEquals(0.1, rowA.getMaxDrawdown(), 1e-9);
        assertEquals(0, rowA.getClosedTradeCount());
        assertEquals(0.0, rowA.getWinRate(), 1e-12);
        assertEquals(0.0, rowA.getTurnoverRate(), 1e-12);

        assertEquals(Agent.Status.NORMAL, rowB.getAgentStatus());
        assertEquals(0, rowB.getTotalErrors());
        assertEquals(0.0, rowB.getMaxDrawdown(), 1e-12);
    }

    @Test
    @DisplayName("a zero-fill agent's return equals the buy-and-hold benchmark")
    void zeroFillReturnMatchesBenchmark() {
        AgentConfig config = new AgentConfig("A", AgentType.AI, 10_000.0,
                Map.of("AAPL", 100), "test", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), Map.of(), Map.of(), 3);
        Agent agent = new Agent(config, new HoldStrategy());

        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0),
                Set.of(), FeeSchedule.ZERO);
        engine.addAccount("A", 10_000.0);
        engine.endowShares("A", "AAPL", 100, 100.0);
        engine.applyPriceShock("AAPL", 1.0);

        Map<String, Agent> agents = new LinkedHashMap<>();
        agents.put("A", agent);
        AppConfig appConfig = new AppConfig(
                Map.of("AAPL", 100.0), Set.of(), List.of(config),
                10, 100, 0, 1.0, 2.0, FeeSchedule.ZERO, false, List.of(), 42,
                Path.of("data-test"), null);
        SimulationMarket market = new SimulationMarket(appConfig, engine, agents);

        LeaderboardRow row = Leaderboard.rank(market).get(0);
        assertEquals(0, row.getFillCount());
        assertEquals(1.0, row.getReturnPercent(), 1e-9);
        assertEquals(1.0, row.getBenchmarkReturnPercent(), 1e-9);
        assertEquals(0.0, row.getExcessReturnPercent(), 1e-9);
        assertEquals(List.of(), Leaderboard.verifyZeroTradeBaseline(List.of(row)));
    }

    private static LeaderboardRow rowOf(List<LeaderboardRow> rows, String agentId) {
        return rows.stream()
                .filter(row -> row.getAgentId().equals(agentId))
                .findFirst()
                .orElseThrow();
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
}
