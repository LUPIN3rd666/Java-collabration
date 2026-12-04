package com.trading.llm;

import java.util.concurrent.CompletableFuture;

/**
 * Client used when no API key is configured.
 *
 * <p>It is deliberately distinguishable from a transport failure: the strategy
 * treats "not configured" as a warning and keeps the agent alive in WAIT state,
 * instead of counting failures until it halts.</p>
 */
public final class DisabledLlmClient implements LlmClient {

    @Override
    public boolean isConfigured() {
        return false;
    }

    @Override
    public CompletableFuture<String> complete(LlmRequest request) {
        return CompletableFuture.failedFuture(
                new LlmException("LLM API key is not configured"));
    }
}
