package com.trading.llm;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real JDK HttpClient against a loopback OpenAI-compatible server.
 */
class HttpLlmClientTest {

    private HttpServer server;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private volatile int status = 200;
    private volatile long delayMillis;
    private volatile String responseBody = "{\"choices\":[{\"message\":{\"content\":"
            + "\"{\\\"action\\\":\\\"WAIT\\\"}\"}}]}";

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("sends the OpenAI-compatible request and extracts message.content")
    void sendsAndParses() throws Exception {
        HttpLlmClient client = new HttpLlmClient(endpoint(), "sk-test-key-1234", 3_000);
        String content = client.complete(new LlmRequest("deepseek-chat", "system",
                "user", 0.3, 300)).get(3, TimeUnit.SECONDS);

        assertEquals("{\"action\":\"WAIT\"}", content);
        assertEquals("Bearer sk-test-key-1234", authorization.get());
        assertTrue(requestBody.get().contains("\"model\":\"deepseek-chat\""));
        assertTrue(requestBody.get().contains("\"stream\":false"));
        assertFalse(requestBody.get().contains("sk-test-key-1234"),
                "the key must stay in the header, not the body");
    }

    @Test
    @DisplayName("an HTTP error is surfaced without the API key")
    void httpErrorIsSafe() {
        status = 401;
        responseBody = "{\"error\":\"invalid key\"}";
        HttpLlmClient client = new HttpLlmClient(endpoint(), "sk-test-key-1234", 3_000);

        Exception error = assertThrows(Exception.class,
                () -> client.complete(new LlmRequest("m", "s", "u", 0.3, 100))
                        .get(3, TimeUnit.SECONDS));

        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertTrue(cause.getMessage().contains("401"), cause.getMessage());
        assertFalse(cause.getMessage().contains("sk-test-key-1234"));
    }

    @Test
    @DisplayName("a slow server is cut off by the configured timeout")
    void timeoutIsEnforced() {
        delayMillis = 2_000;
        HttpLlmClient client = new HttpLlmClient(endpoint(), "sk-test-key-1234", 400);

        long started = System.nanoTime();
        assertThrows(ExecutionException.class,
                () -> client.complete(new LlmRequest("m", "s", "u", 0.3, 100))
                        .get(3, TimeUnit.SECONDS));
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
        assertTrue(elapsedMillis < 2_000,
                "timeout should fire before the server responds: " + elapsedMillis + "ms");
    }

    private String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort()
                + "/v1/chat/completions";
    }
}
