package com.trading.simulation;

import java.time.LocalDateTime;

/**
 * One aggregate row of the per-tick equity curve.
 *
 * <p>{@code totalCash} is the sum of all agents' available + frozen cash;
 * {@code totalMarketValue} is total equity minus total cash;
 * {@code totalPositionQty} is the sum of all share holdings across all symbols
 * (available + frozen + T+1).</p>
 */
public final class EquityCurveEvent {

    private final int tick;
    private final LocalDateTime timestamp;
    private final double totalCash;
    private final double totalMarketValue;
    private final double totalEquity;
    private final int totalPositionQty;

    public EquityCurveEvent(int tick, LocalDateTime timestamp, double totalCash,
                            double totalMarketValue, double totalEquity,
                            int totalPositionQty) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!Double.isFinite(totalCash) || !Double.isFinite(totalMarketValue)
                || !Double.isFinite(totalEquity)) {
            throw new IllegalArgumentException("equity values must be finite");
        }
        if (totalPositionQty < 0) {
            throw new IllegalArgumentException("totalPositionQty must be >= 0: "
                    + totalPositionQty);
        }
        this.tick = tick;
        this.timestamp = timestamp == null ? LocalDateTime.now() : timestamp;
        this.totalCash = totalCash;
        this.totalMarketValue = totalMarketValue;
        this.totalEquity = totalEquity;
        this.totalPositionQty = totalPositionQty;
    }

    public int getTick() {
        return tick;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public double getTotalCash() {
        return totalCash;
    }

    public double getTotalMarketValue() {
        return totalMarketValue;
    }

    public double getTotalEquity() {
        return totalEquity;
    }

    public int getTotalPositionQty() {
        return totalPositionQty;
    }

    @Override
    public String toString() {
        return "tick " + tick + " cash=" + totalCash + " marketValue=" + totalMarketValue
                + " equity=" + totalEquity + " qty=" + totalPositionQty;
    }
}
