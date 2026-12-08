package com.trading.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reservation (freeze) accounting, T+1 buckets and equity of an account.
 */
class AccountTest {

    private static final double DELTA = 1e-9;

    @Test
    @DisplayName("buy settlement consumes frozen cash and refunds price improvement")
    void freezeAndSettleBuy() {
        Account account = new Account("trader", 1_000.00);

        account.reserveCash(400.00);
        assertEquals(600.00, account.getAvailableCash(), DELTA);
        assertEquals(400.00, account.getFrozenCash(), DELTA);

        // 300 was reserved at the limit price, 250 was actually paid.
        account.settleBuy(300.00, 250.00);
        assertEquals(650.00, account.getAvailableCash(), DELTA);
        assertEquals(100.00, account.getFrozenCash(), DELTA);

        account.releaseCash(100.00);
        assertEquals(750.00, account.getAvailableCash(), DELTA);
        assertEquals(0.00, account.getFrozenCash(), DELTA);
    }

    @Test
    @DisplayName("share reservation moves shares between buckets and settle consumes them")
    void freezeAndSettleSell() {
        Account account = new Account("trader", 1_000.00);
        account.addShares("AAPL", 100);

        account.reserveShares("AAPL", 40);
        assertEquals(60, account.getAvailableShares("AAPL"));
        assertEquals(40, account.getFrozenShares("AAPL"));
        assertEquals(100, account.getTotalShares("AAPL"));

        account.settleSell("AAPL", 40, 4_000.00);
        assertEquals(60, account.getAvailableShares("AAPL"));
        assertEquals(0, account.getFrozenShares("AAPL"));
        assertEquals(5_000.00, account.getAvailableCash(), DELTA);
    }

    @Test
    @DisplayName("equity counts both available and frozen resources")
    void equityIncludesFrozenResources() {
        Account account = new Account("trader", 1_000.00);
        account.addShares("X", 5);
        account.reserveShares("X", 2);

        Map<String, Double> prices = Map.of("X", 10.0);
        assertEquals(1_050.00, account.getEquity(prices), DELTA);
        assertEquals(5.00, account.getReturnRate(prices), DELTA);
    }

    @Test
    @DisplayName("average cost tracks buys, stays on partial sells and disappears when flat")
    void averageCostTracksBuysAndSells() {
        Account account = new Account("trader", 10_000.00);

        account.addShares("AAPL", 100, 100.00);
        assertEquals(100.00, account.getAverageCost("AAPL"), DELTA);

        account.addBoughtShares("AAPL", 100, 200.00);
        assertEquals(150.00, account.getAverageCost("AAPL"), DELTA);
        assertEquals(200, account.getTotalShares("AAPL"));

        // Sell the sellable 100; the remaining T+1 100 keeps the average cost.
        account.reserveShares("AAPL", 100);
        account.settleSell("AAPL", 100, 20_000.00);
        assertEquals(150.00, account.getAverageCost("AAPL"), DELTA);
        assertEquals(100, account.getTotalShares("AAPL"));

        // After the rollover the last 100 shares can be sold, and the cost entry disappears.
        account.applyDayRollover();
        account.reserveShares("AAPL", 100);
        account.settleSell("AAPL", 100, 15_000.00);
        assertEquals(0.00, account.getAverageCost("AAPL"), DELTA);
        assertEquals(0, account.getTotalShares("AAPL"));
    }

    @Test
    @DisplayName("a copy carries the average cost")
    void copyCarriesAverageCost() {
        Account original = new Account("trader", 10_000.00);
        original.addShares("AAPL", 100, 123.45);

        Account copy = original.copy();

        assertEquals(123.45, copy.getAverageCost("AAPL"), DELTA);
        assertEquals(12_345.00, copy.getPositionCost("AAPL"), DELTA);
    }

    @Test
    @DisplayName("T+1 shares are locked until the day rollover")
    void t1SharesAreLockedUntilRollover() {
        Account account = new Account("trader", 1_000.00);
        account.addBoughtShares("AAPL", 100);

        assertEquals(100, account.getTodayBoughtShares("AAPL"));
        assertEquals(0, account.getAvailableShares("AAPL"));
        assertEquals(100, account.getTotalShares("AAPL"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> account.reserveShares("AAPL", 100));
        assertTrue(ex.getMessage().contains("T+1"));

        account.applyDayRollover();
        assertEquals(0, account.getTodayBoughtShares("AAPL"));
        assertEquals(100, account.getAvailableShares("AAPL"));

        account.reserveShares("AAPL", 100);
        assertEquals(100, account.getFrozenShares("AAPL"));
    }

    @Test
    @DisplayName("equity counts T+1 shares, which are still owned")
    void equityIncludesT1Shares() {
        Account account = new Account("trader", 1_000.00);
        account.addBoughtShares("X", 5);

        Map<String, Double> prices = Map.of("X", 10.0);
        assertEquals(1_050.00, account.getEquity(prices), DELTA);
    }

    @Test
    @DisplayName("reserving more than available is refused")
    void cannotOverdraw() {
        Account account = new Account("trader", 100.00);
        assertThrows(IllegalStateException.class, () -> account.reserveCash(101.00));

        account.addShares("AAPL", 1);
        assertThrows(IllegalStateException.class, () -> account.reserveShares("AAPL", 2));
    }

    @Test
    @DisplayName("a copy is independent from the original, including the T+1 bucket")
    void copyIsIndependent() {
        Account original = new Account("trader", 1_000.00);
        original.addShares("AAPL", 3);
        original.addBoughtShares("AAPL", 4);

        Account copy = original.copy();
        copy.addCash(500.00);
        copy.addShares("AAPL", 2);

        assertEquals(1_000.00, original.getAvailableCash(), DELTA);
        assertEquals(3, original.getAvailableShares("AAPL"));
        assertEquals(4, original.getTodayBoughtShares("AAPL"));
        assertEquals(1_500.00, copy.getAvailableCash(), DELTA);
        assertEquals(5, copy.getAvailableShares("AAPL"));
        assertEquals(4, copy.getTodayBoughtShares("AAPL"));
    }
}
