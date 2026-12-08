package com.trading.config;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hot-list parsing and merge with the fixed backup pool.
 */
class HotStockConfigTest {

    private static final String HOT_JSON = """
            {"data":{"diff":[
              {"f12":"600519","f14":"贵州茅台","f2":1500.0},
              {"f12":"000001","f14":"平安银行","f2":10.5},
              {"f12":"300750","f14":"宁德时代","f2":"-"},
              {"f12":"","f14":"bad","f2":1.0}
            ]}}
            """;

    private String previousHotFlag;

    @BeforeEach
    void capture() {
        previousHotFlag = System.getProperty("stocks.hot.enabled");
    }

    @AfterEach
    void reset() {
        if (previousHotFlag == null) {
            System.clearProperty("stocks.hot.enabled");
        } else {
            System.setProperty("stocks.hot.enabled", previousHotFlag);
        }
        HotStockProvider.reset();
    }

    @Test
    @DisplayName("parser keeps valid A-share rows and skips suspended codes")
    void parsesRows() throws Exception {
        List<HotStock> hot = HotStockFetcher.parse(HOT_JSON, 10);

        assertEquals(2, hot.size());
        assertEquals("600519", hot.get(0).getSymbol());
        assertEquals(1500.0, hot.get(0).getPrice(), 1e-9);
        assertEquals("000001", hot.get(1).getSymbol());
    }

    @Test
    @DisplayName("hot and backup pools are merged, backup keeps explicit prices")
    void mergesPools() {
        System.setProperty("stocks.hot.enabled", "false");
        java.util.Properties properties = new java.util.Properties();
        properties.setProperty("stocks.backup", "AAPL");
        properties.setProperty("AAPL", "100.00");
        properties.setProperty("agent.human.count", "1");
        properties.setProperty("agent.human.initial.balance", "10000.00");

        AppConfig config = ConfigLoader.fromProperties(properties, null);

        assertEquals(1, config.getStocks().size());
        assertEquals(100.0, config.getStocks().get("AAPL"), 1e-9);
        assertTrue(config.getStocks().containsKey("AAPL"));
    }

    @Test
    @DisplayName("a startup hot fetch is merged with the fixed backup pool")
    void fetchesHotAndMerges() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hot", exchange -> {
            byte[] body = HOT_JSON.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            System.setProperty("stocks.hot.enabled", "true");
            java.util.Properties properties = new java.util.Properties();
            properties.setProperty("stocks.backup", "AAPL");
            properties.setProperty("AAPL", "100.00");
            properties.setProperty("stocks.hot.enabled", "true");
            properties.setProperty("stocks.hot.url",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/hot");
            properties.setProperty("stocks.hot.limit", "10");
            properties.setProperty("stocks.hot.timeout.ms", "2000");
            properties.setProperty("agent.human.count", "1");
            properties.setProperty("agent.human.initial.balance", "10000.00");

            AppConfig config = ConfigLoader.fromProperties(properties, null);

            // 600519 costs 150,000 per 100-share lot, far above the 5,000
            // per-symbol amount, so it is removed instead of becoming a
            // one-sided dead book. 000001 and AAPL remain tradable.
            assertEquals(2, config.getStocks().size());
            assertFalse(config.getStocks().containsKey("600519"));
            assertEquals(10.5, config.getStocks().get("000001"), 1e-9);
            assertEquals(100.0, config.getStocks().get("AAPL"), 1e-9);
        } finally {
            server.stop(0);
        }
    }
}
