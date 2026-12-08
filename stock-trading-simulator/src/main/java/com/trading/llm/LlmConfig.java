package com.trading.llm;

import java.util.Locale;

/**
 * Global LLM settings, parsed once at start-up and cached in {@code AppConfig}.
 *
 * <p>Per-agent overrides (model, system prompt, trigger, interval) are resolved
 * by {@link LlmSettings} from the agent's cached strategy parameters, so the
 * tick loop never touches a properties file.</p>
 */
public final class LlmConfig {

    public static final String DEFAULT_ENDPOINT = "https://api.deepseek.com/v1/chat/completions";
    public static final String DEFAULT_MODEL = "deepseek-chat";
    public static final String DEFAULT_SYSTEM_PROMPT =
            "你是A股短线交易员。只输出一行JSON，不要解释、不要markdown。"
                    + "IMB=买五总量/卖五总量，SPR=买卖价差百分比。"
                    + "IMB>=3且SPR<=1.0%时 BUY（价格=卖一价）；"
                    + "IMB<=0.33且SPR<=1.0%时 SELL（价格=买一价）；其余 WAIT。"
                    + "动作仅限 WAIT/BUY/SELL/CANCEL。";

    /** Free / low-cost OpenAI-compatible presets; select with {@code llm.provider}. */
    public static final String SILICONFLOW_ENDPOINT =
            "https://api.siliconflow.cn/v1/chat/completions";
    public static final String SILICONFLOW_MODEL = "Qwen/Qwen2.5-7B-Instruct";
    public static final String OPENROUTER_ENDPOINT =
            "https://openrouter.ai/api/v1/chat/completions";
    public static final String OPENROUTER_MODEL = "meta-llama/llama-3.2-3b-instruct:free";
    public static final String OLLAMA_ENDPOINT = "http://localhost:11434/v1/chat/completions";
    public static final String OLLAMA_MODEL = "qwen2.5:7b";

    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final String systemPrompt;
    private final double temperature;
    private final int maxTokens;
    private final long timeoutMillis;
    private final Trigger trigger;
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

    /** When the LLM should be asked for a decision. */
    public enum Trigger {
        /** Once per simulation tick (still limited by the cooldown). */
        TICK,
        /** Only when the configured K-line bar closes. */
        KLINE,
        /** Only when a 1-minute price move or an order-book anomaly is detected. */
        EVENT
    }

    /**
     * Backward-compatible constructor: cooldown disabled and EVENT thresholds at
     * their defaults. Production configuration goes through the full constructor.
     */
    public LlmConfig(String endpoint, String apiKey, String model, String systemPrompt,
                     double temperature, int maxTokens, long timeoutMillis,
                     Trigger trigger, int klineMinutes, int minIntervalTicks,
                     int maxConsecutiveFailures, boolean logPayload, int maxBars) {
        this(endpoint, apiKey, model, systemPrompt, temperature, maxTokens, timeoutMillis,
                trigger, klineMinutes, minIntervalTicks, maxConsecutiveFailures, logPayload,
                maxBars, 0, 1.5, 5.0, 200, 8, 0, 1.5);
    }

    public LlmConfig(String endpoint, String apiKey, String model, String systemPrompt,
                     double temperature, int maxTokens, long timeoutMillis,
                     Trigger trigger, int klineMinutes, int minIntervalTicks,
                     int maxConsecutiveFailures, boolean logPayload, int maxBars,
                     int minIntervalSeconds, double eventPriceChangePercent,
                     double eventBookImbalanceRatio, int eventBookMinDepth, int maxSymbols,
                     int eventHeartbeatSeconds, double eventSpreadPercent) {
        this.endpoint = requireText(endpoint, "llm.endpoint");
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = requireText(model, "llm.model");
        this.systemPrompt = requireText(systemPrompt, "llm.system.prompt");
        if (!(temperature >= 0) || temperature > 2) {
            throw new IllegalArgumentException("llm.temperature must be in [0, 2]: " + temperature);
        }
        if (maxTokens < 32 || maxTokens > 8192) {
            throw new IllegalArgumentException("llm.max.tokens must be in [32, 8192]: " + maxTokens);
        }
        if (timeoutMillis < 500 || timeoutMillis > 120_000) {
            throw new IllegalArgumentException(
                    "llm.timeout.ms must be in [500, 120000]: " + timeoutMillis);
        }
        if (klineMinutes != 5 && klineMinutes != 15) {
            throw new IllegalArgumentException("llm.kline.minutes must be 5 or 15: " + klineMinutes);
        }
        if (minIntervalTicks < 1) {
            throw new IllegalArgumentException(
                    "llm.min.interval.ticks must be >= 1: " + minIntervalTicks);
        }
        if (maxConsecutiveFailures < 1 || maxConsecutiveFailures > 100) {
            throw new IllegalArgumentException(
                    "llm.max.consecutive.failures must be in [1, 100]: " + maxConsecutiveFailures);
        }
        if (maxBars < 1 || maxBars > 60) {
            throw new IllegalArgumentException("llm.max.bars must be in [1, 60]: " + maxBars);
        }
        if (minIntervalSeconds < 0) {
            throw new IllegalArgumentException(
                    "llm.min.interval.seconds must be >= 0: " + minIntervalSeconds);
        }
        if (!(eventPriceChangePercent > 0) || eventPriceChangePercent > 100) {
            throw new IllegalArgumentException("llm.event.price.change.percent must be in (0, 100]: "
                    + eventPriceChangePercent);
        }
        if (!(eventBookImbalanceRatio >= 1) || !Double.isFinite(eventBookImbalanceRatio)) {
            throw new IllegalArgumentException(
                    "llm.event.book.imbalance.ratio must be >= 1: " + eventBookImbalanceRatio);
        }
        if (eventBookMinDepth < 0) {
            throw new IllegalArgumentException(
                    "llm.event.book.min.depth must be >= 0: " + eventBookMinDepth);
        }
        if (maxSymbols < 1 || maxSymbols > 50) {
            throw new IllegalArgumentException("llm.prompt.max.symbols must be in [1, 50]: "
                    + maxSymbols);
        }
        if (eventHeartbeatSeconds < 0 || eventHeartbeatSeconds > 86_400) {
            throw new IllegalArgumentException(
                    "llm.event.heartbeat.seconds must be in [0, 86400]: " + eventHeartbeatSeconds);
        }
        if (!(eventSpreadPercent > 0) || eventSpreadPercent > 100
                || !Double.isFinite(eventSpreadPercent)) {
            throw new IllegalArgumentException(
                    "llm.event.spread.percent must be in (0, 100]: " + eventSpreadPercent);
        }
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.timeoutMillis = timeoutMillis;
        this.trigger = trigger == null ? Trigger.EVENT : trigger;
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
     * Defaults used by tests and by the compatibility constructor of
     * {@code AppConfig}. No API key, so an LLM agent stays disabled until one is
     * configured. The default trigger is EVENT with a 60-second cooldown.
     */
    public static LlmConfig defaults() {
        return new LlmConfig(DEFAULT_ENDPOINT, "", DEFAULT_MODEL, DEFAULT_SYSTEM_PROMPT,
                0.2, 120, 8000, Trigger.EVENT, 5, 1, 3, false, 3,
                60, 0.6, 5.0, 200, 6, 60, 1.5);
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * @return whether a non-blank key is configured
     */
    public boolean hasApiKey() {
        return !apiKey.isBlank();
    }

    /**
     * @return masked key safe for logs, for example {@code sk-****abcd}
     */
    public String maskedKey() {
        if (!hasApiKey()) {
            return "(未配置)";
        }
        if (apiKey.length() <= 8) {
            return "****";
        }
        return apiKey.substring(0, 3) + "****" + apiKey.substring(apiKey.length() - 4);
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

    public Trigger getTrigger() {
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

    /**
     * @return wall-clock minimum gap between two requests of the same agent
     */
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

    /**
     * @return seconds between periodic EVENT-mode reviews even without a market
     *         event; 0 disables the heartbeat
     */
    public int getEventHeartbeatSeconds() {
        return eventHeartbeatSeconds;
    }

    /**
     * @return spread (in percent) that counts as a book anomaly worth a request
     */
    public double getEventSpreadPercent() {
        return eventSpreadPercent;
    }

    private static String requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + " must not be blank");
        }
        return value.trim();
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT,
                "LlmConfig[endpoint=%s, model=%s, key=%s, trigger=%s, kline=%dm, "
                        + "minInterval=%ds, timeout=%dms, maxFailures=%d, logPayload=%s]",
                endpoint, model, maskedKey(), trigger, klineMinutes,
                minIntervalSeconds, timeoutMillis, maxConsecutiveFailures, logPayload);
    }
}
