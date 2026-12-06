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
    private final int minIntervalSeconds;
    private final double eventPriceChangePercent;
    private final double eventBookImbalanceRatio;
    private final int eventBookMinDepth;
    private final int maxSymbols;
    private final int eventHeartbeatSeconds;
    private final double eventSpreadPercent;

    /**
     * Backward-compatible constructor used by tests: cooldown disabled and EVENT
     * thresholds at their defaults.
     */
    public LlmSettings(String agentId, String endpoint, String apiKey, String model,
                       String systemPrompt, double temperature, int maxTokens,
                       long timeoutMillis, LlmConfig.Trigger trigger, int klineMinutes,
                       int minIntervalTicks, int maxConsecutiveFailures,
                       boolean logPayload, int maxBars) {
        this(agentId, endpoint, apiKey, model, systemPrompt, temperature, maxTokens,
                timeoutMillis, trigger, klineMinutes, minIntervalTicks, maxConsecutiveFailures,
                logPayload, maxBars, 0, 1.5, 5.0, 200, 8, 0, 1.5);
    }

    public LlmSettings(String agentId, String endpoint, String apiKey, String model,
                       String systemPrompt, double temperature, int maxTokens,
                       long timeoutMillis, LlmConfig.Trigger trigger, int klineMinutes,
                       int minIntervalTicks, int maxConsecutiveFailures,
                       boolean logPayload, int maxBars, int minIntervalSeconds,
                       double eventPriceChangePercent, double eventBookImbalanceRatio,
                       int eventBookMinDepth, int maxSymbols, int eventHeartbeatSeconds,
                       double eventSpreadPercent) {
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
        this.minIntervalSeconds = minIntervalSeconds;
        this.eventPriceChangePercent = eventPriceChangePercent;
        this.eventBookImbalanceRatio = eventBookImbalanceRatio;
        this.eventBookMinDepth = eventBookMinDepth;
        this.maxSymbols = maxSymbols;
        this.eventHeartbeatSeconds = eventHeartbeatSeconds;
        this.eventSpreadPercent = eventSpreadPercent;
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
            throw new IllegalArgumentException(
                    "llm.trigger must be TICK, KLINE or EVENT: " + triggerName);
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
                agent.getIntParam("llm.max.bars", global.getMaxBars()),
                // Hard floor: a per-agent override can raise the cooldown but
                // never lower it below one minute.
                Math.max(60, agent.getIntParam(
                        "llm.min.interval.seconds", global.getMinIntervalSeconds())),
                agent.getDoubleParam("llm.event.price.change.percent",
                        global.getEventPriceChangePercent()),
                agent.getDoubleParam("llm.event.book.imbalance.ratio",
                        global.getEventBookImbalanceRatio()),
                agent.getIntParam("llm.event.book.min.depth", global.getEventBookMinDepth()),
                agent.getIntParam("llm.prompt.max.symbols", global.getMaxSymbols()),
                agent.getIntParam("llm.event.heartbeat.seconds",
                        global.getEventHeartbeatSeconds()),
                agent.getDoubleParam("llm.event.spread.percent",
                        global.getEventSpreadPercent()));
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

    public int getMinIntervalSeconds() {
        return minIntervalSeconds;
    }

    public double getEventPriceChangePercent() {
        return eventPriceChangePercent;
    }

    public double getEventBookImbalanceRatio() {
        return eventBookImbalanceRatio;
    }

    public int getEventBookMinDepth() {
        return eventBookMinDepth;
    }

    public int getMaxSymbols() {
        return maxSymbols;
    }

    public int getEventHeartbeatSeconds() {
        return eventHeartbeatSeconds;
    }

    public double getEventSpreadPercent() {
        return eventSpreadPercent;
    }

    @Override
    public String toString() {
        return "LlmSettings[" + agentId + ", model=" + model + ", trigger=" + trigger
                + ", cooldown=" + minIntervalSeconds + "s, kline=" + klineMinutes
                + "m, maxFailures=" + maxConsecutiveFailures + ']';
    }
}
