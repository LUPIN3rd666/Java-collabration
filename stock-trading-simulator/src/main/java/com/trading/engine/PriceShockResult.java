package com.trading.engine;

import java.util.Locale;

/**
 * Result of applying one exogenous price shock.
 *
 * <p>The requested percentage may be larger than what A-share limits allow.
 * {@link #isClamped()} tells the caller that the target price was cut at the
 * daily limit; the event log can still record the actual applied move.</p>
 */
public final class PriceShockResult {

    private final String symbol;
    private final double requestedPercent;
    private final double appliedPercent;
    private final double previousPrice;
    private final double newPrice;
    private final double limitUp;
    private final double limitDown;
    private final boolean clamped;

    public PriceShockResult(String symbol, double requestedPercent, double appliedPercent,
                            double previousPrice, double newPrice,
                            double limitUp, double limitDown, boolean clamped) {
        this.symbol = symbol;
        this.requestedPercent = requestedPercent;
        this.appliedPercent = appliedPercent;
        this.previousPrice = previousPrice;
        this.newPrice = newPrice;
        this.limitUp = limitUp;
        this.limitDown = limitDown;
        this.clamped = clamped;
    }

    public String getSymbol() {
        return symbol;
    }

    public double getRequestedPercent() {
        return requestedPercent;
    }

    /**
     * @return actual percentage change after clamping to the daily band
     */
    public double getAppliedPercent() {
        return appliedPercent;
    }

    public double getPreviousPrice() {
        return previousPrice;
    }

    public double getNewPrice() {
        return newPrice;
    }

    public double getLimitUp() {
        return limitUp;
    }

    public double getLimitDown() {
        return limitDown;
    }

    public boolean isClamped() {
        return clamped;
    }

    @Override
    public String toString() {
        return String.format(Locale.US,
                "%s requested %+.2f%% applied %+.2f%% %.2f -> %.2f%s",
                symbol, requestedPercent, appliedPercent, previousPrice, newPrice,
                clamped ? " (clamped)" : "");
    }
}
