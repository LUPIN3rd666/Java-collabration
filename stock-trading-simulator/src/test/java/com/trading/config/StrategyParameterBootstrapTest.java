package com.trading.config;

import com.trading.simulation.MarketBootstrap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invalid strategy parameters must stop the simulation at start-up, with a
 * message that names the agent and the parameter.
 */
class StrategyParameterBootstrapTest {

    @Test
    @DisplayName("a zero MA window fails during market bootstrap")
    void zeroWindowFailsAtBootstrap() {
        Properties properties = momentumProperties();
        properties.setProperty("strategy.ma.short", "0");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> MarketBootstrap.create(ConfigLoader.fromProperties(properties, null)));

        assertTrue(ex.getMessage().contains("ma.short"), ex.getMessage());
        assertTrue(ex.getMessage().contains("Human_1"), ex.getMessage());
    }

    @Test
    @DisplayName("short must be lower than long")
    void shortNotLowerThanLongFails() {
        Properties properties = momentumProperties();
        properties.setProperty("strategy.ma.short", "10");
        properties.setProperty("strategy.ma.long", "5");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> MarketBootstrap.create(ConfigLoader.fromProperties(properties, null)));

        assertTrue(ex.getMessage().contains("ma.long"), ex.getMessage());
    }

    @Test
    @DisplayName("a malformed integer fails with a parsing message, not a silent default")
    void malformedIntegerFails() {
        Properties properties = momentumProperties();
        properties.setProperty("agent.Human_1.strategy.ma.short", "abc");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> MarketBootstrap.create(ConfigLoader.fromProperties(properties, null)));

        assertTrue(ex.getMessage().contains("not an integer"), ex.getMessage());
        assertTrue(ex.getMessage().contains("ma.short"), ex.getMessage());
    }

    @Test
    @DisplayName("an out-of-range position fraction fails")
    void invalidPositionFractionFails() {
        Properties properties = momentumProperties();
        properties.setProperty("strategy.position.fraction", "1.5");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> MarketBootstrap.create(ConfigLoader.fromProperties(properties, null)));

        assertTrue(ex.getMessage().contains("position.fraction"), ex.getMessage());
    }

    private static Properties momentumProperties() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.human.strategies", "momentum");
        properties.setProperty("agent.ai.count", "0");
        return properties;
    }
}
