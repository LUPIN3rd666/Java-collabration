package com.example.trading.agent;

import com.example.trading.engine.MatchingEngine;
import com.example.trading.model.Account;
import com.example.trading.model.Order;
import com.example.trading.model.Side;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * AI 交易员。
 */
public class AITrader extends Agent {
    private static final long ORDER_TTL_MS = 60_000L;

    private final long intervalMs;
    private final Random rnd = ThreadLocalRandom.current();
    private final LlmClient llm = new LlmClient();
    private long lastCallMs = 0;

    public AITrader(String id, Account acc, MatchingEngine engine, long intervalMs) {
        super(id, acc, engine);
        this.intervalMs = intervalMs;
    }

    @Override public void run() {
        while (running) {
            try {
                Thread.sleep(intervalMs);
                decide();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                System.err.println("[" + id + "] error: " + e.getMessage());
            }
        }
    }

    private void decide() {
        Map<String, Double> prices = engine.getLastPrices();
        if (prices.isEmpty()) return;
        List<String> syms = new ArrayList<>(prices.keySet());
        String sym = syms.get(rnd.nextInt(syms.size()));
        double last = prices.get(sym);

        if (llm.isAvailable() && System.currentTimeMillis() - lastCallMs >= 1000) {
            lastCallMs = System.currentTimeMillis();
            LlmClient.Decision d = llm.decide(buildPrompt(sym, last));
            if (!"HOLD".equals(d.action)) {
                double price = Math.min(last * 1.02, Math.max(last * 0.98, d.price));
                submit(sym, d.action, price, d.quantity);
            }
            return;
        }

        Side side = rnd.nextBoolean() ? Side.BUY : Side.SELL;
        double price = last * (1 + (rnd.nextDouble() - 0.5) * 0.04);
        int qty = 1 + rnd.nextInt(20);
        submit(sym, side.name(), price, qty);
    }

    private void submit(String sym, String action, double price, int qty) {
        Side side;
        try { side = Side.valueOf(action); } catch (Exception e) { return; }
        if (side == Side.BUY && !account.hasCash(price * qty)) return;
        if (side == Side.SELL && !account.hasShares(sym, qty)) return;
        double rounded = Math.round(price * 100.0) / 100.0;
        engine.submitOrder(new Order(id, sym, side, rounded, qty, ORDER_TTL_MS));
    }

    private String buildPrompt(String sym, double last) {
        return "Symbol: " + sym + ", last: " + String.format(Locale.US, "%.2f", last)
             + ", cash: " + account.getCash() + ", holding: " + account.getHolding(sym);
    }
}
