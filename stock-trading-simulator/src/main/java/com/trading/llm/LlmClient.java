package com.trading.llm;

import java.util.concurrent.CompletableFuture;

/**
 * Minimal async transport for an OpenAI-compatible chat completion endpoint.
 *
 * <p>Implementations must never block the caller. The simulation thread only
 * schedules the request; the result is delivered through the returned future.</p>
 */
public interface LlmClient {

    /**
     * @return whether an API key/endpoint is configured
     */
    boolean isConfigured();

    /**
     * Sends one chat-completion request.
     *
     * @return future completing with the assistant message content
     */
    CompletableFuture<String> complete(LlmRequest request);
}
