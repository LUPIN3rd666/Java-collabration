package com.trading.config;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Backward-compatible trading-desk roles.
 *
 * <p>The default mapping must not change iteration 1-4 behaviour:
 * HUMAN -> MANUAL, AI -> STRATEGY. Explicit config can promote any agent to
 * LLM (UI placeholder).</p>
 */
class TraderKindConfigTest {

    @Test
    @DisplayName("bundled pool keeps MANUAL desks manual and LLM desks LLM")
    void bundledConfigUsesPoolRoles() {
        AppConfig config = ConfigLoader.loadDefault();

        for (AgentConfig agent : config.getAgents()) {
            TraderKind expected;
            if (agent.getId().startsWith("Manual_")) {
                expected = TraderKind.MANUAL;
            } else if (agent.getId().startsWith("LLM_")) {
                expected = TraderKind.LLM;
            } else {
                expected = TraderKind.STRATEGY;
            }
            assertEquals(expected, agent.getTraderKind(), agent.getId());
        }
    }

    @Test
    @DisplayName("per-agent role override is parsed case-insensitively")
    void perAgentOverrideIsParsed() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.ai.count", "1");
        properties.setProperty("agent.AI_1.trader.kind", "llm");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        // Human_1 (MANUAL by default) + AI_1 (explicit LLM).
        assertEquals(2, config.getAgents().size());
        assertEquals(TraderKind.MANUAL, config.getAgents().get(0).getTraderKind());
        assertEquals(TraderKind.LLM, config.getAgents().get(1).getTraderKind());
    }

    @Test
    @DisplayName("group-level role applies to every generated agent")
    void groupRoleApplies() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.human.count", "2");
        properties.setProperty("agent.human.trader.kind", "strategy");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(2, config.getAgents().size());
        assertTrue(config.getAgents().stream()
                .allMatch(agent -> agent.getTraderKind() == TraderKind.STRATEGY));
    }

    @Test
    @DisplayName("an unknown role is rejected with a clear message")
    void unknownRoleIsRejected() {
        Properties properties = minimalProperties();
        properties.setProperty("agent.Human_1.trader.kind", "BROKER");

        ConfigException ex = assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
        assertTrue(ex.getMessage().contains("MANUAL"));
    }

    @Test
    @DisplayName("the legacy AgentConfig constructor derives the role")
    void legacyConstructorDerivesRole() {
        AgentConfig human = new AgentConfig("H", AgentType.HUMAN, 1000.0,
                java.util.Map.of(), "random");
        AgentConfig ai = new AgentConfig("A", AgentType.AI, 1000.0,
                java.util.Map.of(), "random");

        assertEquals(TraderKind.MANUAL, human.getTraderKind());
        assertEquals(TraderKind.STRATEGY, ai.getTraderKind());
    }

    private static Properties minimalProperties() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "0");
        return properties;
    }
}
