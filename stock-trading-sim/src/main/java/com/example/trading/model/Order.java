package com.example.trading.model;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 订单。
 */
public class Order {
    private static final AtomicLong SEQ = new AtomicLong(0);

    public final long id;
    public final String traderId;
    public final String symbol;
    public final Side side;
    public final double price;
    public final long timestamp;
    public final long expireAtMs;
    private int remaining;

    public Order(String traderId, String symbol, Side side, double price, int qty) {
        this(traderId, symbol, side, price, qty, Long.MAX_VALUE);
    }

    public Order(String traderId, String symbol, Side side, double price, int qty, long ttlMs) {
        this.id = SEQ.incrementAndGet();
        this.traderId = traderId;
        this.symbol = symbol;
        this.side = side;
        this.price = price;
        this.remaining = qty;
        this.timestamp = System.nanoTime();
        this.expireAtMs = (ttlMs == Long.MAX_VALUE) ? Long.MAX_VALUE : System.currentTimeMillis() + ttlMs;
    }

    public int getRemaining() { return remaining; }
    public boolean isFilled() { return remaining <= 0; }
    public void reduce(int qty) { remaining -= qty; }
    public boolean isExpired(long nowMs) { return expireAtMs != Long.MAX_VALUE && nowMs >= expireAtMs; }
}