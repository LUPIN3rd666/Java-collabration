package com.trading.strategy;

import com.trading.model.Account;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mean-reversion rule: buy below the SMA, sell above it, hold in between.
 */
class MeanReversionStrategyTest {

    private static final String SYMBOL = StrategyTestSupport.SYMBOL;

    @Test
    @DisplayName("a price below the SMA by more than the threshold buys a full lot")
    void buysBelowTheSma() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(3, 2.0);
        Account account = StrategyTestSupport.account(100_000.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                90.0, List.of(100.0, 100.0, 90.0), account, 5));

        assertTrue(intent.isOrder());
        assertEquals(Action.BUY, intent.getAction());
        assertEquals(300, intent.getQuantity());
        assertEquals(90.05, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("mean-reversion"));
        assertTrue(intent.getRationale().contains("SMA3"));
    }

    @Test
    @DisplayName("a price above the SMA by more than the threshold sells the position")
    void sellsAboveTheSma() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(3, 2.0);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                110.0, List.of(100.0, 100.0, 110.0), account, 5));

        assertTrue(intent.isOrder());
        assertEquals(Action.SELL, intent.getAction());
        assertEquals(100, intent.getQuantity());
        assertEquals(109.95, intent.getPrice(), 1e-9);
        assertTrue(intent.getRationale().contains("+"));
    }

    @Test
    @DisplayName("a price inside the band holds")
    void holdsInsideTheBand() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(3, 2.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                100.5, List.of(100.0, 100.0, 100.5),
                StrategyTestSupport.account(100_000.0), 5));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("closest"),
                intent.getRationale());
    }

    @Test
    @DisplayName("the strategy reports warming up until the window is filled")
    void waitsForHistory() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(3, 2.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                100.0, List.of(100.0, 100.0),
                StrategyTestSupport.account(100_000.0), 2));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("warming up"),
                intent.getRationale());
    }

    @Test
    @DisplayName("a signal is ignored when cash cannot fund one lot")
    void ignoresUnaffordableBuy() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(3, 2.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                90.0, List.of(100.0, 100.0, 90.0),
                StrategyTestSupport.account(50.0), 5));

        assertFalse(intent.isOrder());
        assertTrue(intent.getRationale().contains("not actionable"),
                intent.getRationale());
    }

    @Test
    @DisplayName("Bollinger mode trades a 0.16% move that percent mode would ignore")
    void bollingerTriggersOnSmallDeviation() {
        MeanReversionStrategy strategy = new MeanReversionStrategy(5, 2.0, 1.0, 2);
        Account account = StrategyTestSupport.account(100_000.0);
        account.addShares(SYMBOL, 100, 100.0);

        OrderIntent intent = strategy.decide(StrategyTestSupport.context(
                100.20, List.of(100.0, 100.0, 100.0, 100.0, 100.20), account, 5));

        assertTrue(intent.isOrder());
        assertEquals(Action.SELL, intent.getAction());
        assertTrue(intent.getRationale().contains("z "), intent.getRationale());
    }

    @Test
    @DisplayName("the SMA helper averages only the last window")
    void averageUsesTheFixedWindow() {
        assertEquals(100.0,
                MeanReversionStrategy.averageLast(List.of(90.0, 100.0, 110.0), 3), 1e-9);
        assertEquals(105.0,
                MeanReversionStrategy.averageLast(List.of(90.0, 100.0, 110.0), 2), 1e-9);
    }
}
