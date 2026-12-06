package com.trading.config;

import com.trading.model.AgentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Layered lookup and typed parsing of the generic strategy parameters.
 */
class AgentConfigTest {

    @Test
    @DisplayName("per-agent value beats the global default, which beats the caller default")
    void layeredLookupOrder() {
        AgentConfig agent = agent(
                Map.of("ma.short", "5", "ma.long", "20", "buy.threshold", "0.02"),
                Map.of("ma.short", "3"));

        assertEquals(3, agent.getIntParam("ma.short", 99));
        assertEquals(20, agent.getIntParam("ma.long", 99));
        assertEquals(0.02, agent.getDoubleParam("buy.threshold", 99.0), 1e-12);
        assertEquals(42, agent.getIntParam("missing.key", 42));
    }

    @Test
    @DisplayName("typed getters parse ints, doubles, booleans and strings")
    void typedGetters() {
        AgentConfig agent = agent(Map.of(
                "int.value", "7",
                "double.value", "1.25",
                "bool.true", "yes",
                "bool.false", "0",
                "string.value", " hello "), Map.of());

        assertEquals(7, agent.getIntParam("int.value", 0));
        assertEquals(1.25, agent.getDoubleParam("double.value", 0.0), 1e-12);
        assertTrue(agent.getBoolParam("bool.true", false));
        assertFalse(agent.getBoolParam("bool.false", true));
        assertEquals("hello", agent.getStringParam("string.value", "fallback"));
        assertEquals("fallback", agent.getStringParam("missing", "fallback"));
    }

    @Test
    @DisplayName("a malformed integer names the agent, key and value")
    void invalidIntegerIsExplicit() {
        AgentConfig agent = agent(Map.of("ma.short", "abc"), Map.of());

        ConfigException ex = assertThrows(ConfigException.class,
                () -> agent.getIntParam("ma.short", 3));

        assertTrue(ex.getMessage().contains("AI_1"), ex.getMessage());
        assertTrue(ex.getMessage().contains("ma.short"), ex.getMessage());
        assertTrue(ex.getMessage().contains("abc"), ex.getMessage());
        assertTrue(ex.getMessage().contains("global default"), ex.getMessage());
    }

    @Test
    @DisplayName("malformed doubles and booleans are rejected, not silently defaulted")
    void invalidNumbersAndBooleansAreExplicit() {
        AgentConfig badDouble = agent(Map.of(), Map.of("position.fraction", "1.2.3"));
        assertThrows(ConfigException.class,
                () -> badDouble.getDoubleParam("position.fraction", 1.0));

        AgentConfig badBool = agent(Map.of("flag", "maybe"), Map.of());
        assertThrows(ConfigException.class, () -> badBool.getBoolParam("flag", false));
    }

    @Test
    @DisplayName("a present but blank value is a configuration error")
    void blankValueIsRejected() {
        AgentConfig agent = agent(Map.of("ma.short", "  "), Map.of());

        ConfigException ex = assertThrows(ConfigException.class,
                () -> agent.getIntParam("ma.short", 3));
        assertTrue(ex.getMessage().contains("blank"), ex.getMessage());
    }

    @Test
    @DisplayName("the effective map is merged, immutable and keeps the override source")
    void effectiveMapIsMergedAndImmutable() {
        AgentConfig agent = agent(
                Map.of("ma.short", "5", "ma.long", "20"),
                Map.of("ma.short", "3"));

        assertEquals(Map.of("ma.short", "3", "ma.long", "20"),
                agent.getEffectiveStrategyParams());
        assertEquals(agent.getEffectiveStrategyParams(), agent.getStrategyParams());
        assertEquals("5", agent.getGlobalStrategyParams().get("ma.short"));
        assertEquals("3", agent.getAgentStrategyParams().get("ma.short"));
        assertThrows(UnsupportedOperationException.class,
                () -> agent.getEffectiveStrategyParams().put("x", "y"));
    }

    @Test
    @DisplayName("an override source is named in the error message")
    void overrideSourceIsNamed() {
        AgentConfig agent = agent(Map.of("ma.short", "5"), Map.of("ma.short", "x"));

        ConfigException ex = assertThrows(ConfigException.class,
                () -> agent.getIntParam("ma.short", 3));
        assertTrue(ex.getMessage().contains("agent override"), ex.getMessage());
    }

    private static AgentConfig agent(Map<String, String> global, Map<String, String> local) {
        return new AgentConfig("AI_1", AgentType.AI, 100_000.0, Map.of(),
                "momentum", 1, false, RiskControlConfig.disabled(),
                StrategyParameters.defaults(), global, local);
    }
}
