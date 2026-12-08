package com.trading.llm;

import com.trading.engine.MatchingEngine;
import com.trading.model.Account;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.strategy.ActiveOrderView;
import com.trading.strategy.LlmSnapshotOptions;
import com.trading.strategy.StrategyContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Token-budget and content requirements of the compact text prompt.
 */
class LlmPromptBuilderTest {

    @Test
    @DisplayName("compact prompt carries account, orders, quotes and rules as plain text")
    void promptIsCompactButComplete() {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0, "GOOGL", 200.0));
        engine.addAccount("LLM_1", 100_000);
        engine.endowShares("LLM_1", "AAPL", 500, 100.0);
        var resting = engine.submitLimitOrder("LLM_1", "AAPL", Side.BUY, 99.00, 100);

        Account account = engine.getAccount("LLM_1").copy();
        Map<String, Double> prices = engine.getLastPrices();
        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        Map<String, PriceBand> bands = new LinkedHashMap<>();
        for (String symbol : engine.getSymbols()) {
            depths.put(symbol, engine.getMarketDepth(symbol, 3));
            bands.put(symbol, engine.getPriceBand(symbol));
        }

        Trade trade = new Trade(1, 1, "AAPL", 100.0, 100, "LLM_1", "OTHER",
                1, 2, LocalDateTime.now());
        StrategyContext context = new StrategyContext(
                "LLM_1", account, prices, depths, bands,
                Map.of("AAPL", List.of(99.0, 100.0), "GOOGL", List.of(200.0, 200.0)),
                List.of(resting.getId()), Set.of("AAPL"),
                FeeSchedule.ZERO, 2.0, LlmSnapshotOptions.FULL, 5,
                Map.of("AAPL", 9_900.0), 9_900.0,
                List.of(new ActiveOrderView(resting.getId(), "AAPL", Side.BUY, 99.0, 100)),
                List.of(trade));

        LlmSettings settings = new LlmSettings("LLM_1",
                "http://localhost", "test-key", "deepseek-chat", "system",
                0.2, 120, 8000, LlmConfig.Trigger.EVENT, 5, 1, 3, false, 3);
        LlmBarAggregator bars = new LlmBarAggregator();
        Map<String, Long> volumes = Map.of("AAPL", 10L, "GOOGL", 5L);
        for (int tick = 1; tick <= 5; tick++) {
            bars.update(tick, prices, volumes);
        }

        LlmPrompt prompt = LlmPromptBuilder.build(context, settings, bars);
        String user = prompt.getUserPrompt();

        assertTrue(user.contains("T=5 "));
        assertTrue(user.contains("POS AAPL 500(avail 500)@100.00"));
        assertTrue(user.contains("ORD #" + resting.getId() + " BUY AAPL 99.00"));
        assertTrue(user.contains("MKT AAPL 100.00"));
        assertTrue(user.contains("IND AAPL ma5=100.00"));
        assertTrue(user.contains("IMB="));
        assertTrue(user.contains("SPR="));
        assertTrue(user.contains("\"quantity\":100"));
        assertTrue(user.contains("RULE IMB>=3"));
        assertTrue(user.contains("\"action\":\"BUY\""));
        assertTrue(user.contains("只输出一行 JSON"));
        assertFalse(user.contains("\"bids\""));
        assertFalse(user.contains("\"activeOrders\""));
        assertFalse(user.contains("priceHistory"));
        assertTrue(prompt.length() < 2_000, "prompt chars=" + prompt.length());
    }
}
