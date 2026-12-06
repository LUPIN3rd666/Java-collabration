package com.trading.llm;

import com.trading.config.RiskControlConfig;
import com.trading.model.Account;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Trade;
import com.trading.strategy.ActiveOrderView;
import com.trading.strategy.LlmSnapshotOptions;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.RiskControlWrapper;
import com.trading.strategy.StrategyContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A repeated risk-control block must count toward the LLM halt threshold.
 */
class LlmRiskBlockTest {

    @Test
    @DisplayName("three blocked buys halt the LLM agent")
    void riskBlocksCountTowardHalt() {
        MockClient client = new MockClient(
                "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":100.00,\"quantity\":100}");
        LlmTradingStrategy llm = new LlmTradingStrategy(
                new LlmSettings("LLM_1", "http://localhost", "key", "deepseek-chat",
                        "system", 0.3, 300, 8000, LlmConfig.Trigger.TICK, 5, 1, 3,
                        false, 6),
                client, new LlmTelemetry());

        // 1% single-symbol cap: a 10k buy on 100k equity is blocked every time.
        RiskControlWrapper wrapper = new RiskControlWrapper("LLM_1", llm,
                new RiskControlConfig(true, 80, 1, 0, 0, 10, 10));

        for (int tick = 1; tick <= 6; tick++) {
            wrapper.decideAll(context(tick));
        }
        assertFalse(wrapper.isHalted(),
                "a forced-trading prompt must survive a few benign risk blocks");

        for (int tick = 7; tick <= 30; tick++) {
            wrapper.decideAll(context(tick));
        }

        assertTrue(wrapper.isHalted(), "a long run of risk blocks should halt the agent");
        assertTrue(wrapper.getHaltReason().contains("risk-control"),
                wrapper.getHaltReason());
    }

    private static StrategyContext context(int tick) {
        Account account = new Account("LLM_1", 100_000);
        Map<String, Double> prices = Map.of("AAPL", 100.0);
        Map<String, PriceBand> bands = Map.of("AAPL",
                new PriceBand("AAPL", 100.0, false));
        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        depths.put("AAPL", new MarketDepth("AAPL", 100.0,
                List.of(new DepthLevel(99.99, 100, 1)),
                List.of(new DepthLevel(100.01, 100, 1))));
        Map<String, List<Double>> history = Map.of("AAPL", List.of(100.0));
        return new StrategyContext("LLM_1", account, prices, depths, bands, history,
                List.of(), Set.of(), FeeSchedule.ZERO, 2.0,
                LlmSnapshotOptions.FULL, tick, Map.of(), 0.0,
                List.<ActiveOrderView>of(), List.<Trade>of());
    }

    private static final class MockClient implements LlmClient {

        private final String response;

        private MockClient(String response) {
            this.response = response;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public CompletableFuture<String> complete(LlmRequest request) {
            return CompletableFuture.completedFuture(response);
        }
    }
}
