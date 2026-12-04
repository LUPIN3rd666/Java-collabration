package com.trading.llm;

import com.trading.config.AgentConfig;

import java.util.Locale;

/**
 * Per-agent view of the LLM configuration.
 *
 * <p>Global defaults come from {@link LlmConfig}; an agent may override the
 * model, prompt, trigger, timeout and thresholds through the generic
 * {@code strategy.llm.*} / {@code agent.<id>.strategy.llm.*} keys. Everything is
 * resolved once when the strategy is built.</p>
 */
public final class LlmSettings {

    private final String agentId;
    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final String systemPrompt;
    private final double temperature;
    private final int maxTokens;
    private final long timeoutMillis;
    private final LlmConfig.Trigger trigger;
    private final int klineMinutes;
    private final int minIntervalTicks;
    private final int maxConsecutiveFailures;
    private final boolean logPayload;
    private final int maxBars;

    public LlmSettings(String agentId, String endpoint, String apiKey, String model,
                       String systemPrompt, double temperature, int maxTokens,
                       long timeoutMillis, LlmConfig.Trigger trigger, int klineMinutes,
                       int minIntervalTicks, int maxConsecutiveFailures,
                       boolean logPayload, int maxBars) {
        this.agentId = agentId;
        this.endpoint = endpoint;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.systemPrompt = systemPrompt;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.timeoutMillis = timeoutMillis;
        this.trigger = trigger;
        this.klineMinutes = klineMinutes;
        this.minIntervalTicks = minIntervalTicks;
        this.maxConsecutiveFailures = maxConsecutiveFailures;
        this.logPayload = logPayload;
        this.maxBars = maxBars;
    }

    /**
     * Merges the global configuration with the agent's cached overrides.
     */
    public static LlmSettings from(LlmConfig global, AgentConfig agent) {
        String triggerName = agent.getStringParam("llm.trigger", global.getTrigger().name());
        LlmConfig.Trigger trigger;
        try {
            trigger = LlmConfig.Trigger.valueOf(triggerName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("llm.trigger must be TICK or KLINE: " + triggerName);
        }
        String template = agent.getStrategyParams().getOrDefault("llm.prompt.template", "");
        String customPrompt = agent.getStrategyParams().getOrDefault("llm.system.prompt", "");
        String systemPrompt;
        if (template != null && !template.isBlank()) {
            String base = LlmPromptTemplates.systemPrompt(template);
            systemPrompt = customPrompt == null || customPrompt.isBlank()
                    ? base : base + "\n\n【自定义补充】\n" + customPrompt;
        } else if (customPrompt != null && !customPrompt.isBlank()) {
            systemPrompt = customPrompt;
        } else {
            systemPrompt = global.getSystemPrompt();
        }
        return new LlmSettings(
                agent.getId(),
                global.getEndpoint(),
                global.getApiKey(),
                agent.getStringParam("llm.model", global.getModel()),
                systemPrompt,
                agent.getDoubleParam("llm.temperature", global.getTemperature()),
                agent.getIntParam("llm.max.tokens", global.getMaxTokens()),
                agent.getIntParam("llm.timeout.ms", (int) global.getTimeoutMillis()),
                trigger,
                agent.getIntParam("llm.kline.minutes", global.getKlineMinutes()),
                agent.getIntParam("llm.min.interval.ticks", global.getMinIntervalTicks()),
                agent.getIntParam("llm.max.consecutive.failures",
                        global.getMaxConsecutiveFailures()),
                agent.getBoolParam("llm.log.payload", global.isLogPayload()),
                agent.getIntParam("llm.max.bars", global.getMaxBars()));
    }

    public String getAgentId() {
        return agentId;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getApiKey() {
        return apiKey;
    }

    public String getModel() {
        return model;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public double getTemperature() {
        return temperature;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public long getTimeoutMillis() {
        return timeoutMillis;
    }

    public LlmConfig.Trigger getTrigger() {
        return trigger;
    }

    public int getKlineMinutes() {
        return klineMinutes;
    }

    public int getMinIntervalTicks() {
        return minIntervalTicks;
    }

    public int getMaxConsecutiveFailures() {
        return maxConsecutiveFailures;
    }

    public boolean isLogPayload() {
        return logPayload;
    }

    public int getMaxBars() {
        return maxBars;
    }

    @Override
    public String toString() {
        return "LlmSettings[" + agentId + ", model=" + model + ", trigger=" + trigger
                + ", kline=" + klineMinutes + "m, maxFailures=" + maxConsecutiveFailures + ']';
    }
}
