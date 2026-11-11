package com.example.trading.model;

import java.util.HashMap;
import java.util.Map;

/**
 * 交易账户。
 */
public class Account {
    public final String traderId;
    public final double initialCash;
    public final String kind;
    private volatile boolean active = true;
    private double cash;
    private final Map<String, Integer> holdings = new HashMap<>();

    public Account(String traderId, double initialCash) {
        this(traderId, initialCash, traderId.startsWith("AI-") ? "AI" : "HUMAN");
    }

    public Account(String traderId, double initialCash, String kind) {
        this.traderId = traderId;
        this.initialCash = initialCash;
        this.kind = kind;
        this.cash = initialCash;
    }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public synchronized double getCash() { return cash; }
    public synchronized int getHolding(String symbol) { return holdings.getOrDefault(symbol, 0); }
    public synchronized boolean hasCash(double amt) { return cash + 1e-9 >= amt; }
    public synchronized boolean hasShares(String sym, int qty) { return getHolding(sym) >= qty; }

    public synchronized void debit(double amt) {
        if (!hasCash(amt)) throw new IllegalStateException("Insufficient cash");
        cash -= amt;
    }

    public synchronized void credit(double amt) { cash += amt; }
    public synchronized void addShares(String sym, int qty) { holdings.merge(sym, qty, Integer::sum); }

    public synchronized void removeShares(String sym, int qty) {
        int cur = getHolding(sym);
        if (cur < qty) throw new IllegalStateException("Insufficient shares");
        if (cur == qty) holdings.remove(sym);
        else holdings.put(sym, cur - qty);
    }

    public synchronized double equity(Map<String, Double> prices) {
        double eq = cash;
        for (Map.Entry<String, Integer> e : holdings.entrySet())
            eq += e.getValue() * prices.getOrDefault(e.getKey(), 0.0);
        return eq;
    }

    public synchronized double returnRate(Map<String, Double> prices) {
        return (equity(prices) - initialCash) / initialCash * 100.0;
    }

    public synchronized Map<String, Integer> snapshotHoldings() {
        return new HashMap<>(holdings);
    }
}
