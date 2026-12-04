package com.trading.llm;

import com.trading.config.AgentConfig;

/**
 * Shared LLM runtime for one market.
 *
 * <p>One {@link HttpLlmClient} and one {@link LlmTelemetry} are reused by every
 * LLM agent, so the JDK {@code HttpClient} connection pool is not duplicated.
 * Each agent still has its own {@link LlmTradingStrategy} instance, its own
 * pending decision, in-flight flag and bar series.</p>
 */
public final class LlmServices {

    private final LlmConfig config;
    private final LlmClient client;
    private final LlmTelemetry telemetry;

    public LlmServices(LlmConfig config) {
        this(config,
                config.hasApiKey()
                        ? new HttpLlmClient(config.getEndpoint(), config.getApiKey(),
                        config.getTimeoutMillis())
                        : new DisabledLlmClient(),
                new LlmTelemetry());
    }

    /**
     * Test/advanced constructor with an injected client.
     */
    public LlmServices(LlmConfig config, LlmClient client, LlmTelemetry telemetry) {
        this.config = config;
        this.client = client;
        this.telemetry = telemetry;
    }

    public LlmConfig getConfig() {
        return config;
    }

    public LlmClient getClient() {
        return client;
    }

    public LlmTelemetry getTelemetry() {
        return telemetry;
    }

    /**
     * Builds one independent LLM agent from its resolved settings.
     */
    public LlmTradingStrategy createStrategy(AgentConfig agentConfig) {
        return new LlmTradingStrategy(LlmSettings.from(config, agentConfig),
                client, telemetry);
    }
}
