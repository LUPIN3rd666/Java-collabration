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
 * Token-budget and content requirements of the LLM prompt.
 */
class LlmPromptBuilderTest {

    @Test
    @DisplayName("prompt carries account, orders, rules and bars but no book depth")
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
                "LLM_1", account, prices, depths, bands, Map.of("AAPL", List.of(100.0)),
                List.of(resting.getId()), Set.of("AAPL"),
                FeeSchedule.ZERO, 2.0, LlmSnapshotOptions.FULL, 5,
                Map.of("AAPL", 9_900.0), 9_900.0,
                List.of(new ActiveOrderView(resting.getId(), "AAPL", Side.BUY, 99.0, 100)),
                List.of(trade));

        LlmSettings settings = new LlmSettings("LLM_1",
                "http://localhost", "test-key", "deepseek-chat", "system",
                0.3, 300, 8000, LlmConfig.Trigger.TICK, 5, 1, 3, false, 6);
        LlmBarAggregator bars = new LlmBarAggregator();
        Map<String, Long> volumes = Map.of("AAPL", 10L, "GOOGL", 5L);
        for (int tick = 1; tick <= 5; tick++) {
            bars.update(tick, prices, volumes);
        }

        LlmPrompt prompt = LlmPromptBuilder.build(context, settings, bars);
        String user = prompt.getUserPrompt();

        assertTrue(user.contains("\"activeOrders\""));
        assertTrue(user.contains("\"orderId\":" + resting.getId()));
        assertTrue(user.contains("\"side\":\"BUY\""));
        assertTrue(user.contains("\"recentTrades\""));
        assertTrue(user.contains("\"buyLotSize\":100"));
        assertTrue(user.contains("\"bars5m\""));
        assertTrue(user.contains("\"ma5\""));
        assertTrue(user.contains("symbol 必填"));
        assertTrue(user.contains("\"v\":50"), "bars carry a volume field");
        assertTrue(user.contains("\"unrealizedPnl\""));
        assertTrue(user.contains("LLM_1"));
        assertFalse(user.contains("\"bids\""));
        assertFalse(user.contains("\"asks\""));
        assertFalse(user.contains("priceHistory"));
        assertTrue(prompt.length() < 8_000, "prompt chars=" + prompt.length());
    }
}
