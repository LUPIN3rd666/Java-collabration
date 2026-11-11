package com.example.trading.model;

/**
 * 一根 K 线。
 */
public final class Candle {
    public final long bucketStartMs;
    public final double open, high, low, close;
    public final int volume;

    public Candle(long bucketStartMs, double open, double high, double low, double close, int volume) {
        this.bucketStartMs = bucketStartMs;
        this.open = open; this.high = high; this.low = low; this.close = close;
        this.volume = volume;
    }

    public Candle merge(double price, int qty) {
        return new Candle(bucketStartMs, open,
                Math.max(high, price), Math.min(low, price), price, volume + qty);
    }

    public boolean isBullish() { return close >= open; }
}
