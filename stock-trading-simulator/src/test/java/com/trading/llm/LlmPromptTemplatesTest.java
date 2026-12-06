package com.trading.llm;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Built-in personalities and per-agent prompt resolution.
 */
class LlmPromptTemplatesTest {

    @Test
    @DisplayName("all five templates keep the shared A-share/JSON rules")
    void templatesContainCommonRules() {
        assertEquals(5, LlmPromptTemplates.available().size());
        for (String name : LlmPromptTemplates.available()) {
            String prompt = LlmPromptTemplates.systemPrompt(name);
            assertTrue(prompt.contains("T+1"));
            assertTrue(prompt.contains("symbol必填"));
            assertTrue(prompt.contains("只返回JSON"));
        }
    }

    @Test
    @DisplayName("an unknown template is rejected")
    void unknownTemplate() {
        assertThrows(IllegalArgumentException.class,
                () -> LlmPromptTemplates.systemPrompt("nope"));
    }

    @Test
    @DisplayName("per-agent template plus custom suffix is resolved once")
    void perAgentTemplateAndCustomPrompt() {
        AgentConfig agent = new AgentConfig(
                "LLM_1", AgentType.AI, 50_000, Map.of(), "llm", 1, false,
                RiskControlConfig.disabled(), StrategyParameters.defaults(),
                Map.of("llm.prompt.template", "steady",
                        "llm.system.prompt", "额外要求：不要追高。"),
                Map.of(), 3, TraderKind.LLM);

        LlmSettings settings = LlmSettings.from(LlmConfig.defaults(), agent);

        assertTrue(settings.getSystemPrompt().contains("稳健型"));
        assertTrue(settings.getSystemPrompt().contains("额外要求：不要追高。"));
        assertTrue(settings.getSystemPrompt().contains("T+1"));
    }

    @Test
    @DisplayName("model, trigger, period and thresholds are per-agent")
    void perAgentRuntimeSettings() {
        AgentConfig agent = new AgentConfig(
                "LLM_2", AgentType.AI, 50_000, Map.of(), "llm", 1, false,
                RiskControlConfig.disabled(), StrategyParameters.defaults(),
                Map.of("llm.model", "alternate-model",
                        "llm.trigger", "TICK",
                        "llm.kline.minutes", "15",
                        "llm.min.interval.ticks", "7",
                        "llm.max.consecutive.failures", "4"),
                Map.of(), 3, TraderKind.LLM);

        LlmSettings settings = LlmSettings.from(LlmConfig.defaults(), agent);

        assertEquals("alternate-model", settings.getModel());
        assertEquals(LlmConfig.Trigger.TICK, settings.getTrigger());
        assertEquals(15, settings.getKlineMinutes());
        assertEquals(7, settings.getMinIntervalTicks());
        assertEquals(4, settings.getMaxConsecutiveFailures());
    }
}
