package com.trading.event;

import java.util.Locale;
import java.util.Objects;

/**
 * One exogenous event that moved the reference price of the market.
 *
 * <p>The event carries only the event-log fields: tick, type, symbol,
 * requested magnitude and actual applied magnitude. When a shock is clamped at
 * a daily limit, {@link #getAppliedPercent()} differs from
 * {@link #getRequestedPercent()}.</p>
 */
public final class MarketEvent {

    private final int tick;
    private final MarketEventType type;
    private final String symbol;
    private final double requestedPercent;
    private final double appliedPercent;

    /**
     * Creates an event whose requested and applied magnitudes are equal.
     */
    public MarketEvent(int tick, MarketEventType type, String symbol, double changePercent) {
        this(tick, type, symbol, changePercent, changePercent);
    }

    public MarketEvent(int tick, MarketEventType type, String symbol,
                       double requestedPercent, double appliedPercent) {
        if (tick < 0) {
            throw new IllegalArgumentException("tick must be >= 0");
        }
        this.tick = tick;
        this.type = Objects.requireNonNull(type, "type");
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.requestedPercent = requestedPercent;
        this.appliedPercent = appliedPercent;
    }

    public int getTick() {
        return tick;
    }

    public MarketEventType getType() {
        return type;
    }

    /**
     * @return affected symbol; for a market-wide event one event is emitted per
     *         symbol
     */
    public String getSymbol() {
        return symbol;
    }

    /**
     * @return requested shock magnitude, retained for traceability
     */
    public double getRequestedPercent() {
        return requestedPercent;
    }

    /**
     * @return actual move after the daily-limit clamp
     */
    public double getAppliedPercent() {
        return appliedPercent;
    }

    /**
     * Compatibility accessor: the requested magnitude.
     */
    public double getChangePercent() {
        return requestedPercent;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "tick=%d %s %s requested %+.2f%% applied %+.2f%%",
                tick, type, symbol, requestedPercent, appliedPercent);
    }
}
