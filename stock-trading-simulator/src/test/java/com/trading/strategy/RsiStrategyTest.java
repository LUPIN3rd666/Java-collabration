package com.trading.strategy;

import com.trading.model.Account;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RSI rule: sell at/above overbought, buy at/below oversold, hold otherwise.
 */
class RsiStrategyTest {

    private static final String SYMBOL = StrategyTestSupport.SYMBOL;

    @Test
    @DisplayName("RSI at 100 sells the position")
    void sellsWhenOverbought() {
        RsiStrategy strategy = new RsiStrategy(3, 70.0, 30.0);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 10.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                13.0, List.of(10.0, 11.0, 12.0, 13.0), account, 5));

        assertTrue(intent.isOrder());
        assertEquals(Action.SELL, intent.getAction());
        assertEquals(100, intent.getQuantity());
        assertEquals(12.95, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("overbought"));
    }

    @Test
    @DisplayName("RSI at 0 buys a full lot")
    void buysWhenOversold() {
        RsiStrategy strategy = new RsiStrategy(3, 70.0, 30.0);
        Account account = StrategyTestSupport.account(100_000.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                7.0, List.of(10.0, 9.0, 8.0, 7.0), account, 5));

        assertTrue(intent.isOrder());
        assertEquals(Action.BUY, intent.getAction());
        assertEquals(300, intent.getQuantity());
        assertEquals(7.05, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("oversold"));
    }

    @Test
    @DisplayName("RSI inside the band holds")
    void holdsWhenNeutral() {
        RsiStrategy strategy = new RsiStrategy(3, 70.0, 30.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                11.0, List.of(10.0, 11.0, 10.0, 11.0),
                StrategyTestSupport.account(100_000.0), 5));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("no symbol"),
                intent.getRationale());
    }

    @Test
    @DisplayName("the strategy waits for period + 1 prices")
    void waitsForHistory() {
        RsiStrategy strategy = new RsiStrategy(3, 70.0, 30.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                12.0, List.of(10.0, 11.0, 12.0),
                StrategyTestSupport.account(100_000.0), 3));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("warming up"),
                intent.getRationale());
    }

    @Test
    @DisplayName("the fixed-window RSI matches known values")
    void rsiValuesAreCorrect() {
        assertEquals(100.0,
                RsiStrategy.calculateRsi(List.of(10.0, 11.0, 12.0, 13.0), 3), 1e-9);
        assertEquals(0.0,
                RsiStrategy.calculateRsi(List.of(10.0, 9.0, 8.0, 7.0), 3), 1e-9);
        assertEquals(50.0,
                RsiStrategy.calculateRsi(List.of(10.0, 11.0, 10.0, 11.0), 2), 1e-9);
        assertEquals(66.6666666667,
                RsiStrategy.calculateRsi(List.of(10.0, 11.0, 12.0, 11.0), 3), 1e-9);
    }

    @Test
    @DisplayName("an oversold signal is ignored when cash cannot fund one lot")
    void ignoresUnaffordableBuy() {
        RsiStrategy strategy = new RsiStrategy(3, 70.0, 30.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                7.0, List.of(10.0, 9.0, 8.0, 7.0),
                StrategyTestSupport.account(50.0), 5));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("not actionable"),
                intent.getRationale());
    }
}
