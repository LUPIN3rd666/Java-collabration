package com.trading.config;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.model.TraderType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Iteration-7 trader pool: one count per experiment family, with the legacy
 * agent.human/agent.ai groups still working when no trader.* key is present.
 */
class TraderPoolConfigTest {

    @Test
    @DisplayName("pool keys create every family with the configured ids and roles")
    void poolKeysCreateAllFamilies() {
        Properties properties = base();
        properties.setProperty("trader.manual.count", "5");
        properties.setProperty("trader.random.count", "10");
        properties.setProperty("trader.momentum.count", "2");
        properties.setProperty("trader.mean.reversion.count", "2");
        properties.setProperty("trader.grid.count", "2");
        properties.setProperty("trader.rsi.count", "2");
        properties.setProperty("trader.llm.count", "2");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(25, config.getAgents().size());
        assertEquals(List.of("Manual_1", "Manual_2", "Manual_3", "Manual_4", "Manual_5"),
                config.getAgents().subList(0, 5).stream().map(AgentConfig::getId).toList());
        assertEquals("Random_1", config.getAgents().get(5).getId());
        assertEquals("LLM_1", config.getAgents().get(23).getId());

        AgentConfig manual = config.getAgents().get(0);
        assertEquals(AgentType.HUMAN, manual.getType());
        assertEquals(TraderKind.MANUAL, manual.getTraderKind());
        assertEquals("hold", manual.getStrategyName());
        assertEquals(TraderType.MANUAL, manual.getTraderType());

        AgentConfig llm = config.getAgents().get(23);
        assertEquals(TraderKind.LLM, llm.getTraderKind());
        assertEquals("llm", llm.getStrategyName());
        assertEquals(TraderType.LLM, llm.getTraderType());

        assertEquals(TraderType.RANDOM, config.getAgents().get(5).getTraderType());
        assertEquals(TraderType.MOMENTUM, config.getAgents().get(15).getTraderType());
        assertEquals(TraderType.MEAN_REVERSION, config.getAgents().get(17).getTraderType());
        assertEquals(TraderType.GRID, config.getAgents().get(19).getTraderType());
        assertEquals(TraderType.RSI, config.getAgents().get(21).getTraderType());
    }

    @Test
    @DisplayName("per-family balance and interval override the defaults")
    void perFamilyOverrides() {
        Properties properties = base();
        properties.setProperty("trader.manual.count", "1");
        properties.setProperty("trader.manual.initial.balance", "123000.00");
        properties.setProperty("trader.manual.decide.interval.ticks", "4");
        properties.setProperty("trader.llm.count", "1");
        properties.setProperty("trader.llm.initial.balance", "60000.00");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        AgentConfig manual = config.getAgents().get(0);
        assertEquals(123_000.00, manual.getInitialCash(), 1e-9);
        assertEquals(4, manual.getDecideIntervalTick());

        AgentConfig llm = config.getAgents().get(1);
        assertEquals(60_000.00, llm.getInitialCash(), 1e-9);
        assertEquals(1, llm.getDecideIntervalTick());
    }

    @Test
    @DisplayName("legacy agent groups are still parsed when no trader count exists")
    void legacyGroupsStillWork() {
        Properties properties = base();
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "0");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(1, config.getAgents().size());
        assertEquals("Human_1", config.getAgents().get(0).getId());
        assertEquals(TraderKind.MANUAL, config.getAgents().get(0).getTraderKind());
    }

    @Test
    @DisplayName("LLM settings are parsed once and expose the key only masked")
    void llmConfigIsParsed() {
        Properties properties = base();
        properties.setProperty("llm.api.key", "sk-test-secret-1234");
        properties.setProperty("llm.trigger", "TICK");
        properties.setProperty("llm.model", "deepseek-reasoner");
        properties.setProperty("llm.max.consecutive.failures", "5");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertTrue(config.getLlmConfig().hasApiKey());
        assertEquals("deepseek-reasoner", config.getLlmConfig().getModel());
        assertEquals(5, config.getLlmConfig().getMaxConsecutiveFailures());
        assertEquals("sk-****1234", config.getLlmConfig().maskedKey());
        assertTrue(!config.getLlmConfig().toString().contains("sk-test-secret-1234"));
    }

    @Test
    @DisplayName("an invalid trigger is rejected at start-up")
    void invalidTriggerIsRejected() {
        Properties properties = base();
        properties.setProperty("llm.trigger", "EVERY_MINUTE");

        assertThrows(ConfigException.class,
                () -> ConfigLoader.fromProperties(properties, null));
    }

    private static Properties base() {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.initial.shares", "AAPL:10");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");
        properties.setProperty("agent.ai.count", "0");
        return properties;
    }
}
