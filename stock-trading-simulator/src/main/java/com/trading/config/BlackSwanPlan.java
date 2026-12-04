package com.trading.config;

import java.util.Locale;

/**
 * Optional automatic black-swan event, configured once at startup.
 *
 * <p>A plan is active only when {@code blackswan.tick > 0}. The symbol is
 * {@code null} when the event affects every stock.</p>
 */
public final class BlackSwanPlan {

    private final int tick;
    private final String symbol;
    private final double changePercent;

    public BlackSwanPlan(int tick, String symbol, double changePercent) {
        if (tick < 1) {
            throw new IllegalArgumentException("Black-swan tick must be >= 1: " + tick);
        }
        if (!(changePercent > -100) || !Double.isFinite(changePercent)) {
            throw new IllegalArgumentException(
                    "Black-swan change percent must be > -100: " + changePercent);
        }
        if (changePercent == 0) {
            throw new IllegalArgumentException("Black-swan change percent must not be zero");
        }
        this.tick = tick;
        this.symbol = symbol;
        this.changePercent = changePercent;
    }

    public int getTick() {
        return tick;
    }

    /**
     * @return affected symbol, or {@code null} for the whole market
     */
    public String getSymbol() {
        return symbol;
    }

    public double getChangePercent() {
        return changePercent;
    }

    public String getSymbolLabel() {
        return symbol == null ? "ALL" : symbol;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "BlackSwanPlan[tick=%d, symbol=%s, change=%+.2f%%]",
                tick, getSymbolLabel(), changePercent);
    }
}
