package com.trading.metrics;

/**
 * One point of an agent's equity history, recorded after matching and
 * valuation of a tick.
 */
public final class EquityPoint {

    private final int tick;
    private final double equity;

    public EquityPoint(int tick, double equity) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!Double.isFinite(equity)) {
            throw new IllegalArgumentException("equity must be finite: " + equity);
        }
        this.tick = tick;
        this.equity = equity;
    }

    public int getTick() {
        return tick;
    }

    public double getEquity() {
        return equity;
    }

    @Override
    public String toString() {
        return "tick " + tick + " equity=" + equity;
    }
}
