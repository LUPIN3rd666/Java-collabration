package com.trading.simulation;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One row of the long-format market snapshot: a single symbol at a single tick.
 *
 * <p>{@code totalCash} is the sum of every agent's cash (available + frozen);
 * {@code totalPositionQty} is the sum of every agent's shares of this symbol
 * (available + frozen + T+1), not the free float.</p>
 */
public final class MarketSnapshotEvent {

    private final int tick;
    private final LocalDateTime timestamp;
    private final String symbol;
    private final double lastPrice;
    private final double totalCash;
    private final int totalPositionQty;

    public MarketSnapshotEvent(int tick, LocalDateTime timestamp, String symbol,
                               double lastPrice, double totalCash, int totalPositionQty) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!(lastPrice > 0) || !Double.isFinite(lastPrice)) {
            throw new IllegalArgumentException("lastPrice must be positive: " + lastPrice);
        }
        if (!Double.isFinite(totalCash)) {
            throw new IllegalArgumentException("totalCash must be finite: " + totalCash);
        }
        if (totalPositionQty < 0) {
            throw new IllegalArgumentException("totalPositionQty must be >= 0: "
                    + totalPositionQty);
        }
        this.tick = tick;
        this.timestamp = timestamp == null ? LocalDateTime.now() : timestamp;
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.lastPrice = lastPrice;
        this.totalCash = totalCash;
        this.totalPositionQty = totalPositionQty;
    }

    public int getTick() {
        return tick;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public String getSymbol() {
        return symbol;
    }

    public double getLastPrice() {
        return lastPrice;
    }

    public double getTotalCash() {
        return totalCash;
    }

    public int getTotalPositionQty() {
        return totalPositionQty;
    }

    @Override
    public String toString() {
        return "tick " + tick + " " + symbol + " last=" + lastPrice
                + " cash=" + totalCash + " qty=" + totalPositionQty;
    }
}
