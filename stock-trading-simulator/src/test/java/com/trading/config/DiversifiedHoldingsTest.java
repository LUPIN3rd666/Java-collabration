package com.trading.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1: non-manual agents must not all hold the identical opening basket.
 */
class DiversifiedHoldingsTest {

    @Test
    @DisplayName("AI agents receive different rotating subsets, manual keeps the full basket")
    void agentsGetDifferentSubsets() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL,GOOGL,TSLA,MSFT,AMZN");
        properties.setProperty("AAPL", "10.00");
        properties.setProperty("GOOGL", "10.00");
        properties.setProperty("TSLA", "10.00");
        properties.setProperty("MSFT", "10.00");
        properties.setProperty("AMZN", "10.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "4");
        properties.setProperty("agent.ai.initial.balance", "10000.00");
        properties.setProperty("agent.initial.shares",
                "AAPL:100,GOOGL:100,TSLA:100,MSFT:100,AMZN:100");
        properties.setProperty("agent.initial.shares.diversify", "true");
        properties.setProperty("agent.initial.shares.diversify.fraction", "0.6");

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        List<AgentConfig> agents = config.getAgents();
        AgentConfig manual = agents.stream()
                .filter(agent -> agent.getId().startsWith("Human"))
                .findFirst().orElseThrow();
        List<AgentConfig> ai = agents.stream()
                .filter(agent -> agent.getId().startsWith("AI"))
                .toList();

        assertEquals(5, manual.getInitialHoldings().size());
        assertEquals(3, ai.get(0).getInitialHoldings().size());
        assertNotEquals(ai.get(0).getInitialHoldings(), ai.get(1).getInitialHoldings());

        // Rotation covers every symbol at least once across the population.
        java.util.Set<String> covered = new java.util.HashSet<>();
        for (AgentConfig agent : ai) {
            covered.addAll(agent.getInitialHoldings().keySet());
        }
        assertEquals(5, covered.size());
        assertTrue(ai.stream().allMatch(agent -> agent.getInitialCash() == 10_000.0));
    }
}
