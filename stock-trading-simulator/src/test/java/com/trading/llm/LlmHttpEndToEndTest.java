package com.trading.llm;

import com.sun.net.httpserver.HttpServer;
import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real loopback HTTP -> LlmServices -> engine end-to-end test.
 *
 * <p>Unlike the mock-client strategy tests, this exercises the production
 * {@link HttpLlmClient}, JSON envelope, async callback and the next-tick
 * application in the actual simulation runner.</p>
 */
class LlmHttpEndToEndTest {

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String content = "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":100.00,"
                    + "\"quantity\":100,\"reason\":\"loopback\"}";
            String body = "{\"choices\":[{\"message\":{\"content\":"
                    + new com.google.gson.Gson().toJson(content) + "}}]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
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
    @DisplayName("a real HTTP response becomes an engine order through the runner")
    void realHttpResponseReachesEngine(@TempDir Path directory) throws Exception {
        Properties properties = new Properties();
        properties.setProperty("stocks", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("simulation.steps", "2");
        properties.setProperty("simulation.ticks.per.day", "100");
        properties.setProperty("trader.llm.count", "1");
        properties.setProperty("trader.llm.initial.balance", "100000.00");
        properties.setProperty("agent.initial.shares", "AAPL:100");
        properties.setProperty("llm.endpoint", "http://127.0.0.1:"
                + server.getAddress().getPort() + "/v1/chat/completions");
        properties.setProperty("llm.api.key", "test-key");
        properties.setProperty("llm.trigger", "TICK");
        properties.setProperty("llm.min.interval.ticks", "1");
        properties.setProperty("llm.log.payload", "false");
        properties.setProperty("output.directory", directory.toString());

        AppConfig config = ConfigLoader.fromProperties(properties, null);
        SimulationMarket market = MarketBootstrap.create(config);
        new SimulationRunner(market).run(2, 300, null);

        assertTrue(config.getLlmConfig().hasApiKey());
        assertEquals(1, market.getEngine().getActiveOrders("LLM_1").size());
        assertEquals(100, market.getEngine().getActiveOrders("LLM_1").get(0).getQuantity());
    }
}
