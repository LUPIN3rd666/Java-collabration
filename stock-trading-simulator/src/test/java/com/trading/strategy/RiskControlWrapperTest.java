package com.trading.strategy;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.model.Account;
import com.trading.model.AgentType;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Trade;
import com.trading.model.TradingRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rules of the risk-control decorator.
 *
 * <p>The tests use a hand-built {@link StrategyContext}; no engine is needed
 * because the wrapper only reads the account snapshot and the top of the book.
 * This keeps the tests fast and independent from the matching logic.</p>
 */
class RiskControlWrapperTest {

    private static final String AGENT = "AI_1";
    private static final String SYMBOL = "AAPL";

    // ------------------------------------------------------------------
    // 1. Position caps
    // ------------------------------------------------------------------

    @Test
    @DisplayName("total position cap blocks a buy that would exceed it")
    void totalPositionCapBlocksBuy() {
        RiskControlConfig config = new RiskControlConfig(
                true, 5.0, 100.0, 0.0, 0, 100, 10);
        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 100.0)));

        OrderIntent result = wrapper.decide(context(account(100_000.0), 100.0, 1));

        assertFalse(result.isOrder());
        assertTrue(result.getRationale().contains("total position"),
                "rationale should name the total-position rule: " + result.getRationale());
    }

    @Test
    @DisplayName("single-symbol cap blocks a buy that would exceed it")
    void symbolPositionCapBlocksBuy() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 5.0, 0.0, 0, 100, 10);
        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 100.0)));

        OrderIntent result = wrapper.decide(context(account(100_000.0), 100.0, 1));

        assertFalse(result.isOrder());
        assertTrue(result.getRationale().contains("AAPL position"),
                "rationale should name the symbol rule: " + result.getRationale());
    }

    @Test
    @DisplayName("sells are always allowed, even when the account is over the caps")
    void sellsAreNotBlockedByCaps() {
        RiskControlConfig config = new RiskControlConfig(
                true, 1.0, 1.0, 0.0, 0, 100, 10);
        Account account = account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        RiskControlWrapper wrapper = wrapper(config, fixed(sell(100, 100.0)));

        OrderIntent result = wrapper.decide(context(account, 100.0, 1));

        assertTrue(result.isOrder());
        assertEquals(Action.SELL, result.getAction());
    }

    @Test
    @DisplayName("two buys in one batch cannot jointly break the total cap")
    void batchBuysAreCheckedCumulatively() {
        RiskControlConfig config = new RiskControlConfig(
                true, 80.0, 100.0, 0.0, 0, 100, 10);
        TradingStrategy delegate = batch(List.of(
                buy(400, 100.0), buy(400, 100.0), buy(400, 100.0), buy(400, 100.0)));
        RiskControlWrapper wrapper = wrapper(config, delegate);

        List<OrderIntent> result = wrapper.decideAll(context(account(100_000.0), 100.0, 1));

        assertEquals(4, result.size());
        assertEquals(Action.BUY, result.get(0).getAction());
        assertEquals(Action.BUY, result.get(1).getAction());
        assertFalse(result.get(2).isOrder(), "third buy would reach 120%");
        assertFalse(result.get(3).isOrder(), "fourth buy would reach 160%");
        assertTrue(result.get(2).getRationale().contains("total position"));
    }

    @Test
    @DisplayName("resting buy orders already count toward the position caps")
    void pendingBuysCountTowardCaps() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 20.0, 0.0, 0, 100, 10);
        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 100.0)));

        OrderIntent result = wrapper.decide(context(account(100_000.0), 100.0, 1,
                Map.of(SYMBOL, 15_000.0), 15_000.0));

        assertFalse(result.isOrder());
        assertTrue(result.getRationale().contains("AAPL position"),
                result.getRationale());
    }

    // ------------------------------------------------------------------
    // 2. Stop loss
    // ------------------------------------------------------------------

    @Test
    @DisplayName("stop loss sells every sellable share at the best bid and overrides the child")
    void stopLossSellsAllSellableShares() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 100.0, 8.0, 0, 100, 10);
        Account account = account(80_000.0);
        account.addShares(SYMBOL, 100, 200.0);

        TradingStrategy child = new TradingStrategy() {
            @Override
            public String getName() {
                return "must-not-be-called";
            }

            @Override
            public OrderIntent decide(StrategyContext context) {
                throw new AssertionError("stop loss must short-circuit the child strategy");
            }
        };
        RiskControlWrapper wrapper = wrapper(config, child);

        List<OrderIntent> result = wrapper.decideAll(context(account, 170.0, 3));

        assertEquals(1, result.size());
        OrderIntent intent = result.get(0);
        assertEquals(Action.SELL, intent.getAction());
        assertEquals(100, intent.getQuantity());
        assertEquals(169.95, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("stop-loss"));
        assertTrue(intent.getRationale().contains("-15.00%"));
    }

    @Test
    @DisplayName("a losing position locked by T+1 cannot be sold and blocks the child")
    void stopLossRespectsT1Lock() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 100.0, 8.0, 0, 100, 10);
        Account account = account(80_000.0);
        account.addBoughtShares(SYMBOL, 100, 200.0); // today's shares, sellable tomorrow

        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 170.0)));

        List<OrderIntent> result = wrapper.decideAll(context(account, 170.0, 3));

        assertEquals(1, result.size());
        assertFalse(result.get(0).isOrder());
        assertTrue(result.get(0).getRationale().contains("T+1"),
                result.get(0).getRationale());
    }

    @Test
    @DisplayName("a resting sell order is not misreported as a T+1 lock")
    void stopLossWithRestingOrderReportsTheRightReason() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 100.0, 8.0, 0, 100, 10);
        Account account = account(80_000.0);
        account.addShares(SYMBOL, 100, 200.0);
        account.reserveShares(SYMBOL, 100); // a sell order is already resting

        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 170.0)));

        List<OrderIntent> result = wrapper.decideAll(context(account, 170.0, 3));

        assertEquals(1, result.size());
        assertFalse(result.get(0).isOrder());
        assertTrue(result.get(0).getRationale().contains("sell order resting"),
                result.get(0).getRationale());
        assertFalse(result.get(0).getRationale().contains("T+1"));
    }

    // ------------------------------------------------------------------
    // 3. Cooldown
    // ------------------------------------------------------------------

    @Test
    @DisplayName("a fill starts a cooldown of the configured number of ticks")
    void cooldownBlocksThenReleases() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 100.0, 0.0, 3, 10, 10);
        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 100.0)));

        assertTrue(wrapper.decide(context(account(100_000.0), 100.0, 1)).isOrder());
        wrapper.onTrade(trade(AGENT, "other"));

        OrderIntent blocked = wrapper.decide(context(account(100_000.0), 100.0, 2));
        assertFalse(blocked.isOrder());
        assertTrue(blocked.getRationale().contains("cooldown"), blocked.getRationale());

        OrderIntent released = wrapper.decide(context(account(100_000.0), 100.0, 4));
        assertTrue(released.isOrder(), "after 3 ticks the cooldown should be over");
    }

    @Test
    @DisplayName("too many fills inside the sliding window pause trading")
    void maxFillsPerWindowPausesTrading() {
        RiskControlConfig config = new RiskControlConfig(
                true, 100.0, 100.0, 0.0, 0, 3, 10);
        RiskControlWrapper wrapper = wrapper(config, fixed(buy(100, 100.0)));

        wrapper.decide(context(account(100_000.0), 100.0, 1));
        wrapper.onTrade(trade(AGENT, "other"));
        wrapper.onTrade(trade(AGENT, "other"));
        wrapper.onTrade(trade(AGENT, "other"));

        OrderIntent blocked = wrapper.decide(context(account(100_000.0), 100.0, 2));
        assertFalse(blocked.isOrder());
        assertTrue(blocked.getRationale().contains("fills"), blocked.getRationale());

        OrderIntent released = wrapper.decide(context(account(100_000.0), 100.0, 12));
        assertTrue(released.isOrder(), "the window should have slid past the old fills");
        assertEquals(0, wrapper.getTrackedFillCount());
    }

    @Test
    @DisplayName("a disabled configuration is a transparent pass-through")
    void disabledConfigurationIsTransparent() {
        RiskControlWrapper wrapper = wrapper(RiskControlConfig.disabled(),
                fixed(buy(10_000, 100.0)));

        OrderIntent result = wrapper.decide(context(account(100_000.0), 100.0, 1));

        assertTrue(result.isOrder());
        assertEquals(Action.BUY, result.getAction());
    }

    // ------------------------------------------------------------------
    // 4. Factory and naming
    // ------------------------------------------------------------------

    @Test
    @DisplayName("the factory wraps an enabled agent and exposes risk(base) as its name")
    void factoryWrapsEnabledAgent() {
        RiskControlConfig config = new RiskControlConfig(
                true, 80.0, 30.0, 8.0, 2, 4, 10);
        AgentConfig agentConfig = new AgentConfig(AGENT, AgentType.AI, 100_000.0,
                Map.of(), "random", 1, false, config);

        TradingStrategy strategy = StrategyFactory.create(agentConfig, 7, 2.0);

        assertInstanceOf(RiskControlWrapper.class, strategy);
        assertEquals("risk(random)", strategy.getName());
    }

    @Test
    @DisplayName("the wrapper forwards a strategy's periodic cancel request")
    void shouldCancelOwnOrdersIsDelegated() {
        TradingStrategy delegate = new TradingStrategy() {
            @Override
            public String getName() {
                return "cancel-test";
            }

            @Override
            public OrderIntent decide(StrategyContext context) {
                return OrderIntent.hold("test");
            }

            @Override
            public boolean shouldCancelOwnOrders(int tick) {
                return tick >= 2;
            }
        };
        RiskControlWrapper wrapper = new RiskControlWrapper(AGENT, delegate,
                new RiskControlConfig(true, 80.0, 30.0, 8.0, 2, 4, 10));

        assertFalse(wrapper.shouldCancelOwnOrders(1));
        assertTrue(wrapper.shouldCancelOwnOrders(2));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static RiskControlWrapper wrapper(RiskControlConfig config,
                                              TradingStrategy delegate) {
        return new RiskControlWrapper(AGENT, delegate, config);
    }

    private static Account account(double cash) {
        return new Account(AGENT, cash);
    }

    private static OrderIntent buy(int quantity, double price) {
        return OrderIntent.buy(SYMBOL, price, quantity, "test buy");
    }

    private static OrderIntent sell(int quantity, double price) {
        return OrderIntent.sell(SYMBOL, price, quantity, "test sell");
    }

    private static TradingStrategy fixed(OrderIntent intent) {
        return new TradingStrategy() {
            @Override
            public String getName() {
                return "fixed";
            }

            @Override
            public OrderIntent decide(StrategyContext context) {
                return intent;
            }
        };
    }

    private static TradingStrategy batch(List<OrderIntent> intents) {
        return new TradingStrategy() {
            @Override
            public String getName() {
                return "batch";
            }

            @Override
            public OrderIntent decide(StrategyContext context) {
                return intents.get(0);
            }

            @Override
            public List<OrderIntent> decideAll(StrategyContext context) {
                return intents;
            }
        };
    }

    private static Trade trade(String buyer, String seller) {
        return new Trade(1, 1, SYMBOL, 100.0, 100, buyer, seller,
                1, 2, LocalDateTime.now());
    }

    /**
     * Builds a context with one symbol, a one-cent spread and the given tick.
     * A fresh account copy is taken by {@link StrategyContext}.
     */
    private static StrategyContext context(Account account, double lastPrice, int tick) {
        return context(account, lastPrice, tick, Map.of(), 0.0);
    }

    /**
     * Builds a context with one symbol, a one-cent spread, the given tick and
     * optional resting buy exposure.
     */
    private static StrategyContext context(Account account, double lastPrice, int tick,
                                           Map<String, Double> openBuyBySymbol,
                                           double openBuyNotional) {
        double bid = TradingRules.roundToCent(lastPrice - 0.05);
        double ask = TradingRules.roundToCent(lastPrice + 0.05);

        Map<String, Double> prices = Map.of(SYMBOL, lastPrice);
        Map<String, MarketDepth> depths = Map.of(SYMBOL, new MarketDepth(
                SYMBOL, lastPrice,
                List.of(new DepthLevel(bid, 10_000, 1)),
                List.of(new DepthLevel(ask, 10_000, 1))));
        Map<String, PriceBand> bands = Map.of(SYMBOL, new PriceBand(SYMBOL, lastPrice, false));
        Map<String, List<Double>> history = Map.of(SYMBOL, List.of(lastPrice));

        return new StrategyContext(AGENT, account, prices, depths, bands, history,
                List.of(), Set.of(), FeeSchedule.ZERO, 2.0, LlmSnapshotOptions.FULL, tick,
                openBuyBySymbol, openBuyNotional);
    }
}
