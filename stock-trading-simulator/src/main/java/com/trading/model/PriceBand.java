package com.trading.model;

import java.util.Locale;

/**
 * Daily price band of one stock, derived from its previous close.
 *
 * <p>An ordinary stock may move ±10% per day, an ST stock ±5%. Prices are
 * rounded half-up to the one-cent tick, exactly like the exchange does.</p>
 */
public final class PriceBand {

    private final String symbol;
    private final double preClose;
    private final double limitUp;
    private final double limitDown;
    private final boolean st;

    public PriceBand(String symbol, double preClose, boolean st) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol is required.");
        }
        if (!(preClose > 0) || !Double.isFinite(preClose)) {
            throw new IllegalArgumentException("Previous close must be positive: " + preClose);
        }
        this.symbol = symbol;
        this.preClose = preClose;
        this.st = st;
        this.limitUp = TradingRules.limitUp(preClose, st);
        this.limitDown = TradingRules.limitDown(preClose, st);
    }

    public String getSymbol() {
        return symbol;
    }

    public double getPreClose() {
        return preClose;
    }

    public double getLimitUp() {
        return limitUp;
    }

    public double getLimitDown() {
        return limitDown;
    }

    public boolean isSt() {
        return st;
    }

    /**
     * @return limit in percent, 10 for a normal stock and 5 for an ST stock
     */
    public double getLimitPercent() {
        return TradingRules.priceLimitPercent(st);
    }

    /**
     * @return {@code true} when the price is inside the band, boundaries included
     */
    public boolean isWithin(double price) {
        return price + 1e-9 >= limitDown && price - 1e-9 <= limitUp;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "%s[preClose=%.2f, limitDown=%.2f, limitUp=%.2f, st=%s]",
                symbol, preClose, limitDown, limitUp, st);
    }
}
