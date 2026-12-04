package com.trading.ui.javafx.model;

import com.trading.config.AgentConfig;
import com.trading.config.ConfigLoader;
import com.trading.config.AppConfig;
import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Strategy panel visibility, validation and next-run overrides.
 */
class StrategyParameterFormTest {

    @Test
    @DisplayName("only STRATEGY shows the strategy parameter panel")
    void strategyPanelVisibility() {
        assertTrue(TradingPolicy.canConfigureStrategy(TraderKind.STRATEGY));
        assertFalse(TradingPolicy.canConfigureStrategy(TraderKind.MANUAL));
        assertFalse(TradingPolicy.canConfigureStrategy(TraderKind.LLM));
    }

    @Test
    @DisplayName("the form is populated from the agent configuration")
    void fromAgentConfig() {
        AgentConfig config = ConfigLoader.loadDefault().getAgents().stream()
                .filter(agent -> agent.getTraderKind() == TraderKind.STRATEGY)
                .findFirst().orElseThrow();

        StrategyParameterForm form = StrategyParameterForm.from(config);

        assertEquals(config.getStrategyParameters().getGridStepPercent(),
                form.getStepPercent(), 1e-9);
        assertEquals(config.getInitialCash(), form.getInitialCash(), 1e-9);
        assertTrue(form.validate().isEmpty(), String.join("；", form.validate()));
    }

    @Test
    @DisplayName("invalid grid values are rejected")
    void invalidValues() {
        StrategyParameterForm form = new StrategyParameterForm(
                0.0, 150, 0, 5.0, -5.0, -1, 0.0);

        assertFalse(form.validate().isEmpty());
        assertThrows(IllegalStateException.class,
                () -> form.toOverrides(AgentType.AI));
    }

    @Test
    @DisplayName("valid values become backend property overrides")
    void producesOverrides() {
        StrategyParameterForm form = new StrategyParameterForm(
                0.5, 200, 8, -4.0, 6.0, 3, 75000.0);

        Map<String, String> overrides = form.toOverrides(AgentType.AI);

        assertEquals("0.5000", overrides.get("strategy.grid.step.percent"));
        assertEquals("-4.0000", overrides.get("strategy.grid.lower.percent"));
        assertEquals("6.0000", overrides.get("strategy.grid.upper.percent"));
        assertEquals("3", overrides.get("risk.cooldown.ticks"));
        assertEquals("75000.0000", overrides.get("agent.ai.initial.balance"));
        assertFalse(overrides.containsKey("agent.human.initial.balance"));
    }

    @Test
    @DisplayName("range description is informative")
    void rangeDescription() {
        StrategyParameterForm form = new StrategyParameterForm(
                1.0, 100, 5, -5.0, 5.0, 2, 50000.0);
        assertTrue(form.rangeDescription().contains("-5.00%"));
        assertTrue(form.rangeDescription().contains("5.00%"));
    }
}
