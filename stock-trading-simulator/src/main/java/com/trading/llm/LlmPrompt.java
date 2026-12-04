package com.trading.llm;

/**
 * Rendered system/user prompt pair.
 */
public final class LlmPrompt {

    private final String systemPrompt;
    private final String userPrompt;

    public LlmPrompt(String systemPrompt, String userPrompt) {
        this.systemPrompt = systemPrompt;
        this.userPrompt = userPrompt;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public String getUserPrompt() {
        return userPrompt;
    }

    public int length() {
        return systemPrompt.length() + userPrompt.length();
    }

    @Override
    public String toString() {
        return "LlmPrompt[chars=" + length() + ']';
    }
}
