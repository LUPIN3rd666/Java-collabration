package com.trading.strategy;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.model.AgentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Factory registration for the mean-reversion and RSI strategies, including
 * risk wrapping and history requirements.
 */
class StrategyFactoryTest {

    @Test
    @DisplayName("the factory creates both new strategies with the cached parameters")
    void createsNewStrategies() {
        StrategyParameters parameters = new StrategyParameters(7, 3.0, 9, 75.0, 25.0);

        AgentConfig meanConfig = agent("AI_1", "mean-reversion", parameters);
        AgentConfig rsiConfig = agent("AI_2", "rsi", parameters);

        assertInstanceOf(MeanReversionStrategy.class,
                StrategyFactory.create(meanConfig, 1, 2.0));
        assertInstanceOf(RsiStrategy.class,
                StrategyFactory.create(rsiConfig, 1, 2.0));
    }

    @Test
    @DisplayName("the risk decorator wraps the new strategies like any other")
    void riskWrapperWrapsNewStrategies() {
        StrategyParameters parameters = new StrategyParameters(10, 2.0, 14, 70.0, 30.0);
        RiskControlConfig risk = new RiskControlConfig(true, 80, 30, 8, 2, 4, 10);
        AgentConfig config = new AgentConfig("AI_1", AgentType.AI, 100_000.0,
                Map.of(), "mean-reversion", 1, false, risk, parameters);

        TradingStrategy strategy = StrategyFactory.create(config, 1, 2.0);

        assertInstanceOf(RiskControlWrapper.class, strategy);
        assertEquals("risk(mean-reversion)", strategy.getName());
    }

    @Test
    @DisplayName("history requirement follows the configured window, with RSI needing period + 1")
    void historyRequirementUsesParameters() {
        StrategyParameters parameters = new StrategyParameters(12, 2.0, 20, 70.0, 30.0);

        assertEquals(12, StrategyFactory.historyRequirement(
                agent("AI_1", "mean-reversion", parameters)));
        assertEquals(21, StrategyFactory.historyRequirement(
                agent("AI_2", "rsi", parameters)));
        assertEquals(0, StrategyFactory.historyRequirement(
                agent("AI_3", "random", parameters)));
    }

    @Test
    @DisplayName("the factory creates grid and market-maker with their cached parameters")
    void createsGridAndMarketMaker() {
        StrategyParameters parameters = new StrategyParameters(
                10, 2.0, 14, 70.0, 30.0,
                1.5, 100, 4, 0.5, 200, 2);

        assertInstanceOf(GridStrategy.class,
                StrategyFactory.create(agent("AI_1", "grid", parameters), 1, 2.0));
        assertInstanceOf(MarketMakerStrategy.class,
                StrategyFactory.create(agent("AI_2", "market-maker", parameters), 1, 2.0));
    }

    @Test
    @DisplayName("risk wrapping also applies to grid and market-maker")
    void riskWrapsGridAndMarketMaker() {
        StrategyParameters parameters = StrategyParameters.defaults();
        RiskControlConfig risk = new RiskControlConfig(true, 80, 30, 8, 2, 4, 10);

        AgentConfig grid = new AgentConfig("AI_1", AgentType.AI, 100_000.0,
                Map.of(), "grid", 1, false, risk, parameters);
        AgentConfig maker = new AgentConfig("AI_2", AgentType.AI, 100_000.0,
                Map.of(), "market-maker", 1, false, risk, parameters);

        TradingStrategy wrappedGrid = StrategyFactory.create(grid, 1, 2.0);
        TradingStrategy wrappedMaker = StrategyFactory.create(maker, 1, 2.0);

        assertInstanceOf(RiskControlWrapper.class, wrappedGrid);
        assertEquals("risk(grid)", wrappedGrid.getName());
        assertInstanceOf(RiskControlWrapper.class, wrappedMaker);
        assertEquals("risk(market-maker)", wrappedMaker.getName());
    }

    @Test
    @DisplayName("the available list advertises both new names")
    void availableIncludesNewNames() {
        assertTrue(StrategyFactory.available().contains(MeanReversionStrategy.NAME));
        assertTrue(StrategyFactory.available().contains(RsiStrategy.NAME));
        assertTrue(StrategyFactory.available().contains(GridStrategy.NAME));
        assertTrue(StrategyFactory.available().contains(MarketMakerStrategy.NAME));
    }

    private static AgentConfig agent(String id, String strategy,
                                     StrategyParameters parameters) {
        return new AgentConfig(id, AgentType.AI, 100_000.0, Map.of(),
                strategy, 1, false, RiskControlConfig.disabled(), parameters);
    }
}
