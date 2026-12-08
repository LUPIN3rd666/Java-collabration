package com.trading.engine;

import com.trading.model.Account;
import com.trading.model.Side;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stresses the engine with several trading threads.
 *
 * <p>The point is not to make money but to prove two invariants that a broken
 * lock would violate: cash and shares are conserved, and no account ever ends
 * up with a negative balance. The engine is built with the zero-fee schedule so
 * that cash conservation is exact.</p>
 */
class ConcurrencyTest {

    @Test
    @DisplayName("concurrent traders keep cash and shares conserved")
    void concurrentTradersKeepBalancesConsistent() throws Exception {
        MatchingEngine engine = new MatchingEngine(Map.of("AAPL", 100.0));

        int traders = 4;
        int ordersPerTrader = 100;
        for (int i = 0; i < traders; i++) {
            String id = "T" + i;
            engine.addAccount(id, 100_000.00);
            engine.endowShares(id, "AAPL", 100, 100.0);
        }

        double cashBefore = totalCash(engine);
        int sharesBefore = totalShares(engine, "AAPL");

        ExecutorService pool = Executors.newFixedThreadPool(traders);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < traders; t++) {
                final int index = t;
                futures.add(pool.submit(() -> {
                    for (int k = 0; k < ordersPerTrader; k++) {
                        Side side = (k + index) % 2 == 0 ? Side.BUY : Side.SELL;
                        double price = side == Side.BUY ? 101.00 : 99.00;
                        // A-share rule: buys are whole 100-share lots.
                        int quantity = 100 * (1 + (k % 3));
                        try {
                            engine.submitLimitOrder("T" + index, "AAPL", side, price, quantity);
                        } catch (TradingException expected) {
                            // Running out of cash or shares is a legal outcome.
                        }
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(cashBefore, totalCash(engine), 0.05,
                "concurrent trading must not create or destroy cash");
        assertEquals(sharesBefore, totalShares(engine, "AAPL"),
                "concurrent trading must not create or destroy shares");
        assertTrue(engine.getTradeCount() > 0, "the threads should have matched at least once");

        for (Account account : engine.getAccounts()) {
            assertTrue(account.getAvailableCash() >= -1e-6,
                    account.getTraderId() + " has negative cash");
            assertTrue(account.getFrozenCash() >= -1e-6,
                    account.getTraderId() + " has negative frozen cash");
            assertTrue(account.getAvailableShares("AAPL") >= 0,
                    account.getTraderId() + " has negative shares");
            assertTrue(account.getFrozenShares("AAPL") >= 0,
                    account.getTraderId() + " has negative frozen shares");
            assertTrue(account.getTodayBoughtShares("AAPL") >= 0,
                    account.getTraderId() + " has negative T+1 shares");
        }
    }

    private static double totalCash(MatchingEngine engine) {
        double total = 0.0;
        for (Account account : engine.getAccounts()) {
            total += account.getAvailableCash() + account.getFrozenCash();
        }
        return total;
    }

    private static int totalShares(MatchingEngine engine, String symbol) {
        int total = 0;
        for (Account account : engine.getAccounts()) {
            total += account.getTotalShares(symbol);
        }
        return total;
    }
}
