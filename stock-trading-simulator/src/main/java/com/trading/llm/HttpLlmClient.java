package com.trading.llm;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI-compatible chat-completion client built on the JDK HttpClient.
 *
 * <p>The API key is only sent in the {@code Authorization} header. It is never
 * put into the request body, logs or exception messages.</p>
 *
 * <p>DeepSeek, OpenAI and most local gateways share the same
 * {@code /v1/chat/completions} shape, so {@code llm.endpoint} is the only
 * provider-specific setting.</p>
 */
public final class HttpLlmClient implements LlmClient {

    private static final String JSON = "application/json";

    private final String endpoint;
    private final String apiKey;
    private final long timeoutMillis;
    private final HttpClient httpClient;

    public HttpLlmClient(String endpoint, String apiKey, long timeoutMillis) {
        this.endpoint = endpoint;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.timeoutMillis = timeoutMillis;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(5_000, timeoutMillis)))
                .build();
    }

    @Override
    public boolean isConfigured() {
        // Local OpenAI-compatible servers (Ollama, vLLM, LM Studio) usually do
        // not require a key; a blank key is only accepted for a loopback URL.
        return endpoint != null && !endpoint.isBlank()
                && (!apiKey.isBlank() || isLoopback(endpoint));
    }

    private static boolean isLoopback(String url) {
        String lower = url.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("://localhost") || lower.contains("://127.0.0.1")
                || lower.contains("://[::1]");
    }

    @Override
    public CompletableFuture<String> complete(LlmRequest request) {
        if (!isConfigured()) {
            return CompletableFuture.failedFuture(
                    new LlmException("LLM API key is not configured"));
        }

        HttpRequest httpRequest;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofMillis(timeoutMillis))
                    .header("Content-Type", JSON);
            if (!apiKey.isBlank()) {
                builder.header("Authorization", "Bearer " + apiKey);
            }
            httpRequest = builder
                    .POST(HttpRequest.BodyPublishers.ofString(
                            buildBody(request), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException ex) {
            return CompletableFuture.failedFuture(
                    new LlmException("invalid llm.endpoint: " + endpoint, ex));
        }

        return httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString(
                        StandardCharsets.UTF_8))
                .orTimeout(timeoutMillis + 1_000L, TimeUnit.MILLISECONDS)
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new LlmException("LLM HTTP " + response.statusCode() + ": "
                                + truncate(response.body(), 300));
                    }
                    return extractContent(response.body());
                });
    }

    private String buildBody(LlmRequest request) {
        JsonObject root = new JsonObject();
        root.addProperty("model", request.getModel());
        root.addProperty("temperature", request.getTemperature());
        root.addProperty("max_tokens", request.getMaxTokens());
        root.addProperty("stream", false);

        JsonArray messages = new JsonArray();
        messages.add(message("system", request.getSystemPrompt()));
        messages.add(message("user", request.getUserPrompt()));
        root.add("messages", messages);
        return root.toString();
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private static String extractContent(String body) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new LlmException("LLM response has no choices");
            }
            JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
            if (message == null || !message.has("content")) {
                throw new LlmException("LLM response has no message.content");
            }
            return message.get("content").getAsString();
        } catch (LlmException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new LlmException("cannot parse LLM response envelope: " + truncate(body, 200), ex);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String oneLine = value.replace('\n', ' ').replace('\r', ' ');
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "...";
    }

    @Override
    public String toString() {
        return "HttpLlmClient[endpoint=" + endpoint + ", timeout=" + timeoutMillis + "ms]";
    }
}
