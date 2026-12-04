package com.trading.llm;

/**
 * One immutable request handed to an {@link LlmClient}.
 */
public final class LlmRequest {

    private final String model;
    private final String systemPrompt;
    private final String userPrompt;
    private final double temperature;
    private final int maxTokens;

    public LlmRequest(String model, String systemPrompt, String userPrompt,
                      double temperature, int maxTokens) {
        this.model = model;
        this.systemPrompt = systemPrompt;
        this.userPrompt = userPrompt;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
    }

    public String getModel() {
        return model;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public String getUserPrompt() {
        return userPrompt;
    }

    public double getTemperature() {
        return temperature;
    }

    public int getMaxTokens() {
        return maxTokens;
    }
}
