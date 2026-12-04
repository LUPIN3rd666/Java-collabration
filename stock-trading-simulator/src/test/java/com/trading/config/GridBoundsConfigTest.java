package com.trading.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Grid lower/upper bounds are additive: defaults are effectively unbounded and
 * iteration 1-4 configurations keep their behaviour.
 */
class GridBoundsConfigTest {

    @Test
    @DisplayName("defaults are the unbounded -100% / +100% sentinels")
    void defaultsAreUnbounded() {
        StrategyParameters parameters = StrategyParameters.defaults();

        assertEquals(-100.0, parameters.getGridLowerPercent(), 1e-9);
        assertEquals(100.0, parameters.getGridUpperPercent(), 1e-9);
    }

    @Test
    @DisplayName("grid bounds are parsed from config")
    void boundsAreParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.ai.strategies", "grid");
        properties.setProperty("strategy.grid.lower.percent", "-4.5");
        properties.setProperty("strategy.grid.upper.percent", "6.5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        StrategyParameters parameters = config.getAgents().get(1).getStrategyParameters();

        assertEquals(-4.5, parameters.getGridLowerPercent(), 1e-9);
        assertEquals(6.5, parameters.getGridUpperPercent(), 1e-9);
    }

    @Test
    @DisplayName("a lower bound above zero is rejected")
    void positiveLowerBoundIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("strategy.grid.lower.percent", "1.0");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    @Test
    @DisplayName("an inverted range is rejected")
    void invertedRangeIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new StrategyParameters(10, 2.0, 14, 70.0, 30.0,
                        1.0, 100, 5, 5.0, -5.0,
                        0.4, 100, 3));
    }

    private static Properties minimalProperties() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "1");
        properties.setProperty("agent.ai.initial.balance", "10000.00");
        return properties;
    }
}
