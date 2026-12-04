package com.trading.llm;

import com.trading.model.Account;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.strategy.ActiveOrderView;
import com.trading.strategy.LlmSnapshotOptions;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asynchronous scheduling, protocol validation and failure policy of the LLM
 * strategy. No network is used.
 */
class LlmTradingStrategyTest {

    private static final String AGENT = "LLM_1";

    @Test
    @DisplayName("a request is async; its decision is applied on the next tick")
    void asyncDecisionAppliedOnNextTick() {
        MockClient client = new MockClient();
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);
        StrategyContext context = context(1, account(), prices(100.0), bands(100.0),
                List.of());

        assertTrue(strategy.decideAll(context).get(0).getAction().name().equals("HOLD"));
        assertEquals(1, client.calls);
        assertTrue(strategy.isInFlight());
        assertFalse(strategy.decideAll(context(2, account(), prices(100.0), bands(100.0),
                List.of())).get(0).isOrder(), "must not block or duplicate while in flight");

        client.complete("{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":100.00,"
                + "\"quantity\":100,\"reason\":\"breakout\"}");

        OrderIntent intent = strategy.decideAll(context(3, account(), prices(100.0),
                bands(100.0), List.of())).get(0);
        assertTrue(intent.isOrder());
        assertEquals(Side.BUY, side(intent));
        assertEquals(100.0, intent.getPrice(), 1e-9);
        assertEquals(100, intent.getQuantity());
        assertTrue(intent.getRationale().contains("breakout"));
    }

    @Test
    @DisplayName("KLINE trigger only asks when the configured bar closes")
    void klineTriggerWaitsForBarClose() {
        MockClient client = new MockClient();
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.KLINE, 3);

        for (int tick = 1; tick <= 5; tick++) {
            strategy.decideAll(context(tick, account(), prices(100.0), bands(100.0),
                    List.of()));
            strategy.onTickComplete(tick, prices(100.0), Map.of("AAPL", 10L));
        }
        assertEquals(0, client.calls, "the bar closes only after tick 5 completes");

        strategy.decideAll(context(6, account(), prices(100.0), bands(100.0), List.of()));
        assertEquals(1, client.calls, "the request uses the completed 5m bar on tick 6");
    }

    @Test
    @DisplayName("CANCEL is emitted only for the agent's own active order")
    void cancelRequiresOwnership() {
        ActiveOrderView ownOrder = new ActiveOrderView(7, "AAPL", Side.BUY, 99.0, 100);
        MockClient client = new MockClient();
        client.immediate = "{\"action\":\"CANCEL\",\"orderId\":7}";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);

        strategy.decideAll(context(1, account(), prices(100.0), bands(100.0),
                List.of(ownOrder)));
        OrderIntent accepted = strategy.decideAll(context(2, account(), prices(100.0),
                bands(100.0), List.of(ownOrder))).get(0);
        assertTrue(accepted.isCancel());
        assertEquals(7, accepted.getOrderId());
    }

    @Test
    @DisplayName("CANCEL of a foreign order is rejected and counted as a failure")
    void cancelOfForeignOrderIsRejected() {
        ActiveOrderView ownOrder = new ActiveOrderView(7, "AAPL", Side.BUY, 99.0, 100);
        MockClient client = new MockClient();
        client.immediate = "{\"action\":\"CANCEL\",\"orderId\":999}";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);

        strategy.decideAll(context(1, account(), prices(100.0), bands(100.0),
                List.of(ownOrder)));
        OrderIntent intent = strategy.decideAll(context(2, account(), prices(100.0),
                bands(100.0), List.of(ownOrder))).get(0);

        assertFalse(intent.isCancel());
        assertEquals(1, strategy.getConsecutiveFailures());
    }

    @Test
    @DisplayName("an invalid lot quantity is rejected before the engine")
    void invalidQuantityIsCountedAsFailure() {
        MockClient client = new MockClient();
        client.immediate = "{\"action\":\"BUY\",\"symbol\":\"AAPL\",\"price\":100.00,"
                + "\"quantity\":50}";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);

        strategy.decideAll(context(1, account(), prices(100.0), bands(100.0), List.of()));
        OrderIntent intent = strategy.decideAll(context(2, account(), prices(100.0),
                bands(100.0), List.of())).get(0);

        assertFalse(intent.isOrder());
        assertEquals(1, strategy.getConsecutiveFailures());
    }

    @Test
    @DisplayName("consecutive protocol failures halt the strategy")
    void failuresHaltAfterThreshold() {
        MockClient client = new MockClient();
        client.immediate = "not-json";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);

        for (int tick = 1; tick <= 3; tick++) {
            strategy.decideAll(context(tick, account(), prices(100.0), bands(100.0), List.of()));
        }

        assertEquals(3, strategy.getConsecutiveFailures());
        assertTrue(strategy.isHalted());
        assertTrue(strategy.getHaltReason().contains("consecutive failures"));
        strategy.decideAll(context(4, account(), prices(100.0), bands(100.0), List.of()));
        assertEquals(3, client.calls, "a halted strategy must not keep calling the API");
    }

    @Test
    @DisplayName("reset clears failures and the pending decision")
    void resetClearsRuntimeState() {
        MockClient client = new MockClient();
        client.immediate = "not-json";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 1);
        strategy.decideAll(context(1, account(), prices(100.0), bands(100.0), List.of()));
        assertTrue(strategy.isHalted());

        strategy.resetRuntimeState();

        assertNull(strategy.getHaltReason());
        assertEquals(0, strategy.getConsecutiveFailures());
        assertFalse(strategy.isInFlight());
    }

    @Test
    @DisplayName("a missing API key degrades to WAIT without halting")
    void disabledClientWaits() {
        LlmTradingStrategy strategy = new LlmTradingStrategy(
                settings(LlmConfig.Trigger.TICK, 3), new DisabledLlmClient(),
                new LlmTelemetry());

        OrderIntent intent = strategy.decideAll(context(1, account(), prices(100.0),
                bands(100.0), List.of())).get(0);

        assertFalse(intent.isOrder());
        assertFalse(strategy.isHalted());
        assertEquals(0, strategy.getConsecutiveFailures());
    }

    @Test
    @DisplayName("a BUY without symbol is a protocol failure, not a focus fallback")
    void missingSymbolIsRejected() {
        MockClient client = new MockClient();
        client.immediate = "{\"action\":\"BUY\",\"price\":100.00,\"quantity\":100}";
        LlmTradingStrategy strategy = strategy(client, LlmConfig.Trigger.TICK, 3);

        strategy.decideAll(context(1, account(), prices(100.0), bands(100.0), List.of()));
        OrderIntent intent = strategy.decideAll(context(2, account(), prices(100.0),
                bands(100.0), List.of())).get(0);

        assertFalse(intent.isOrder());
        assertTrue(strategy.getConsecutiveFailures() >= 1);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static LlmTradingStrategy strategy(MockClient client, LlmConfig.Trigger trigger,
                                               int maxFailures) {
        return new LlmTradingStrategy(settings(trigger, maxFailures), client,
                new LlmTelemetry());
    }

    private static LlmSettings settings(LlmConfig.Trigger trigger, int maxFailures) {
        return new LlmSettings(AGENT, "http://localhost", "test-key", "deepseek-chat",
                "system", 0.3, 300, 8000, trigger, 5, 1, maxFailures, false, 6);
    }

    private static Account account() {
        Account account = new Account(AGENT, 100_000);
        account.addShares("AAPL", 1_000, 100.0);
        account.addShares("GOOGL", 1_000, 200.0);
        return account;
    }

    private static Map<String, Double> prices(double aapl) {
        Map<String, Double> prices = new LinkedHashMap<>();
        prices.put("AAPL", aapl);
        return prices;
    }

    private static Map<String, PriceBand> bands(double aapl) {
        Map<String, PriceBand> bands = new LinkedHashMap<>();
        bands.put("AAPL", new PriceBand("AAPL", aapl, false));
        return bands;
    }

    private static StrategyContext context(int tick, Account account,
                                           Map<String, Double> prices,
                                           Map<String, PriceBand> bands,
                                           List<ActiveOrderView> activeOrders) {
        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        Map<String, List<Double>> history = new LinkedHashMap<>();
        for (String symbol : prices.keySet()) {
            double price = prices.get(symbol);
            depths.put(symbol, new MarketDepth(symbol, price,
                    List.of(new DepthLevel(price - 0.01, 100, 1)),
                    List.of(new DepthLevel(price + 0.01, 100, 1))));
            history.put(symbol, List.of(price));
        }
        List<Long> ids = activeOrders.stream().map(ActiveOrderView::getOrderId).toList();
        Set<String> symbols = activeOrders.stream().map(ActiveOrderView::getSymbol)
                .collect(java.util.stream.Collectors.toSet());
        return new StrategyContext(AGENT, account, prices, depths, bands, history,
                ids, symbols, FeeSchedule.ZERO, 2.0, LlmSnapshotOptions.FULL, tick,
                Map.of(), 0.0, activeOrders, List.<Trade>of());
    }

    private static Side side(OrderIntent intent) {
        return intent.getAction() == com.trading.strategy.Action.BUY ? Side.BUY : Side.SELL;
    }

    private static final class MockClient implements LlmClient {

        private final List<CompletableFuture<String>> pending = new ArrayList<>();
        private int calls;
        private String immediate;

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public CompletableFuture<String> complete(LlmRequest request) {
            calls++;
            if (immediate != null) {
                return CompletableFuture.completedFuture(immediate);
            }
            CompletableFuture<String> future = new CompletableFuture<>();
            pending.add(future);
            return future;
        }

        private void complete(String json) {
            List<CompletableFuture<String>> copy = new ArrayList<>(pending);
            pending.clear();
            copy.forEach(future -> future.complete(json));
        }
    }
}
