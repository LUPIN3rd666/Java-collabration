package com.trading.strategy;

import com.trading.model.Account;
import com.trading.model.Order;
import com.trading.model.Side;
import com.trading.model.Trade;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Step-grid behaviour: base initialization, one-step buy/sell, duplicate
 * suppression and fill/cancel state tracking.
 */
class GridStrategyTest {

    private static final String AGENT = StrategyTestSupport.AGENT;
    private static final String SYMBOL = StrategyTestSupport.SYMBOL;

    @Test
    @DisplayName("the first decision locks the base and holds")
    void locksBaseOnFirstDecision() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);

        OrderIntent intent = grid.decide(StrategyTestSupport.context(
                100.0, List.of(100.0), StrategyTestSupport.account(100_000.0), 1));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("inside current grid"),
                intent.getRationale());
    }

    @Test
    @DisplayName("one grid down places a passive buy at the new line")
    void buysOneGridDown() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        grid.decide(StrategyTestSupport.context(
                100.0, List.of(100.0), StrategyTestSupport.account(100_000.0), 1));

        OrderIntent intent = grid.decide(StrategyTestSupport.context(
                99.0, List.of(99.0), StrategyTestSupport.account(100_000.0), 2));

        assertTrue(intent.isOrder());
        assertEquals(Action.BUY, intent.getAction());
        assertEquals(100, intent.getQuantity());
        assertEquals(99.00, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("level -1"));
    }

    @Test
    @DisplayName("an active order blocks a second grid order on the same symbol")
    void doesNotDuplicateWhileOrderResting() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));
        grid.decide(StrategyTestSupport.context(99.0, List.of(99.0), account, 2));

        OrderIntent duplicate = grid.decide(StrategyTestSupport.context(
                99.0, List.of(99.0), account, 3, Set.of(SYMBOL)));

        assertFalse(duplicate.isOrder());
        assertTrue(duplicate.getRationale().contains("already resting"),
                duplicate.getRationale());
    }

    @Test
    @DisplayName("a filled buy advances the traded level and allows a sell one grid up")
    void filledBuyAdvancesTheGrid() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));
        grid.decide(StrategyTestSupport.context(99.0, List.of(99.0), account, 2));

        Order order = new Order(1, AGENT, SYMBOL, Side.BUY, 99.00, 100, 1);
        grid.onOrderAccepted(order);
        order.fill(100);
        grid.onTrade(new Trade(1, 1, SYMBOL, 99.00, 100, AGENT, "seller",
                1, 2, LocalDateTime.now()));

        account.addShares(SYMBOL, 100, 100.0);
        OrderIntent sell = grid.decide(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 3));

        assertTrue(sell.isOrder());
        assertEquals(Action.SELL, sell.getAction());
        assertEquals(100.00, sell.getPrice(), 1e-9);
        assertTrue(sell.getRationale().contains("level 0"));
    }

    @Test
    @DisplayName("a cancelled grid order can be placed again at the same level")
    void cancelledOrderCanBeRetried() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));
        grid.decide(StrategyTestSupport.context(99.0, List.of(99.0), account, 2));

        Order order = new Order(1, AGENT, SYMBOL, Side.BUY, 99.00, 100, 1);
        grid.onOrderAccepted(order);
        grid.onOrderCancelled(order);

        OrderIntent retry = grid.decide(StrategyTestSupport.context(
                99.0, List.of(99.0), account, 3));

        assertTrue(retry.isOrder());
        assertEquals(Action.BUY, retry.getAction());
    }

    @Test
    @DisplayName("a level outside max levels stays untouched")
    void outsideMaxLevelsHolds() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));

        OrderIntent intent = grid.decide(StrategyTestSupport.context(
                90.0, List.of(90.0), account, 2));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("outside max"),
                intent.getRationale());
    }

    @Test
    @DisplayName("a price outside the configured grid range is held back")
    void outsideConfiguredRangeHolds() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5, -2.0, 2.0);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));

        OrderIntent outside = grid.decide(StrategyTestSupport.context(
                97.0, List.of(97.0), account, 2));

        assertFalse(outside.isOrder());
        assertTrue(outside.getRationale().contains("outside"),
                outside.getRationale());
    }

    @Test
    @DisplayName("a price inside the configured grid range still trades")
    void insideConfiguredRangeTrades() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5, -2.0, 2.0);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));

        OrderIntent inside = grid.decide(StrategyTestSupport.context(
                98.0, List.of(98.0), account, 2));

        assertTrue(inside.isOrder());
        assertEquals(Action.BUY, inside.getAction());
        assertEquals(98.00, inside.getPrice(), 1e-9);
    }

    @Test
    @DisplayName("a sell signal without inventory is held back")
    void sellWithoutInventoryHolds() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 5);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));
        grid.decide(StrategyTestSupport.context(99.0, List.of(99.0), account, 2));

        Order order = new Order(1, AGENT, SYMBOL, Side.BUY, 99.00, 100, 1);
        grid.onOrderAccepted(order);
        order.fill(100);
        grid.onTrade(new Trade(1, 1, SYMBOL, 99.00, 100, AGENT, "seller",
                1, 2, LocalDateTime.now()));

        OrderIntent sell = grid.decide(StrategyTestSupport.context(
                100.0, List.of(100.0), account, 3));

        assertFalse(sell.isOrder());
        assertTrue(sell.getRationale().contains("insufficient shares"),
                sell.getRationale());
    }

    @Test
    @DisplayName("adaptive spacing collapses to a few ticks in a flat market")
    void adaptiveSpacingUsesTicks() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 0.5, 50, -100, 100,
                14, 1.0, 3, 0.05);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));

        OrderIntent buy = grid.decide(StrategyTestSupport.context(
                99.94, List.of(100.0, 100.0, 100.0), account, 2));

        assertTrue(buy.isOrder());
        assertEquals(Action.BUY, buy.getAction());
        // step = max(3 ticks, ATR=0) clamped to [0.05, 0.50] -> 0.05
        assertEquals(99.95, buy.getPrice(), 1e-9,
                "the order should sit at the grid line near the bid");
        assertTrue(buy.getRationale().contains("step 0.050"), buy.getRationale());
    }

    @Test
    @DisplayName("a deep grid line is pulled to within one tick of the touch")
    void deepGridLineSnapsToTouch() {
        GridStrategy grid = new GridStrategy(AGENT, 100, 1.0, 50, -100, 100,
                0, 0.0, 100, 0.05);
        Account account = StrategyTestSupport.account(100_000.0);
        grid.decide(StrategyTestSupport.context(100.0, List.of(100.0), account, 1));

        OrderIntent buy = grid.decide(StrategyTestSupport.context(
                99.40, List.of(100.0, 99.40), account, 2));

        assertTrue(buy.isOrder());
        // level -1 -> line 99.00, but bid=99.35, so the order is pulled to 99.36
        assertEquals(99.36, buy.getPrice(), 1e-9);
    }
}
