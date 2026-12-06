package com.trading.ui.chart;

import java.time.LocalDateTime;

/**
 * One price observation, used by line mode and by OHLC aggregation.
 */
public final class TickPoint {

    private final int tick;
    private final LocalDateTime time;
    private final double price;
    private final long volume;

    public TickPoint(int tick, LocalDateTime time, double price, long volume) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new IllegalArgumentException("price must be positive: " + price);
        }
        if (volume < 0) {
            throw new IllegalArgumentException("volume must be >= 0: " + volume);
        }
        this.tick = tick;
        this.time = time;
        this.price = price;
        this.volume = volume;
    }

    public int getTick() {
        return tick;
    }

    public LocalDateTime getTime() {
        return time;
    }

    public double getPrice() {
        return price;
    }

    public long getVolume() {
        return volume;
    }
}
