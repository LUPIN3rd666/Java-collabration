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
            "你是一名专业的 A 股交易交易员。你只能依据给出的行情、账户与挂单信息决策，"
                    + "不臆造数据。只输出一个 JSON 对象，不要输出 markdown、解释或多余文字。"
                    + "可选动作：WAIT、BUY、SELL、CANCEL。";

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

    /** When the LLM should be asked for a decision. */
    public enum Trigger {
        /** Once per simulation tick (still limited by minIntervalTicks). */
        TICK,
        /** Only when the configured K-line bar closes. */
        KLINE
    }

    public LlmConfig(String endpoint, String apiKey, String model, String systemPrompt,
                     double temperature, int maxTokens, long timeoutMillis,
                     Trigger trigger, int klineMinutes, int minIntervalTicks,
                     int maxConsecutiveFailures, boolean logPayload, int maxBars) {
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
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.timeoutMillis = timeoutMillis;
        this.trigger = trigger == null ? Trigger.KLINE : trigger;
        this.klineMinutes = klineMinutes;
        this.minIntervalTicks = minIntervalTicks;
        this.maxConsecutiveFailures = maxConsecutiveFailures;
        this.logPayload = logPayload;
        this.maxBars = maxBars;
    }

    /**
     * Defaults used by tests and by the compatibility constructor of
     * {@code AppConfig}. No API key, so an LLM agent stays disabled until one is
     * configured.
     */
    public static LlmConfig defaults() {
        return new LlmConfig(DEFAULT_ENDPOINT, "", DEFAULT_MODEL, DEFAULT_SYSTEM_PROMPT,
                0.3, 300, 8000, Trigger.KLINE, 5, 1, 3, true, 12);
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
                        + "minInterval=%d, timeout=%dms, maxFailures=%d, logPayload=%s]",
                endpoint, model, maskedKey(), trigger, klineMinutes,
                minIntervalTicks, timeoutMillis, maxConsecutiveFailures, logPayload);
    }
}
