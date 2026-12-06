package com.trading.model;

import java.util.Objects;

/**
 * Static attributes of one listed stock, loaded once at start-up.
 *
 * <p>The loader reads {@code SYMBOL.st=true} from {@code config.properties} and
 * assigns it to {@link #isST}. The matching engine only consumes the resulting
 * in-memory flag (through the immutable ST symbol set derived from these
 * objects); order validation never reads the properties file again.</p>
 *
 * <p>The ST flag is mutable only because it is populated by the start-up
 * loader; after loading, treat a {@code Stock} as read-only.</p>
 */
public final class Stock {

    private final String symbol;
    private final double openingPrice;
    private boolean isST;

    public Stock(String symbol, double openingPrice) {
        this(symbol, openingPrice, false);
    }

    public Stock(String symbol, double openingPrice, boolean isST) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Stock symbol must not be blank.");
        }
        if (!(openingPrice > 0) || !Double.isFinite(openingPrice)) {
            throw new IllegalArgumentException("Opening price must be positive: " + openingPrice);
        }
        this.symbol = symbol;
        this.openingPrice = openingPrice;
        this.isST = isST;
    }

    public String getSymbol() {
        return symbol;
    }

    public double getOpeningPrice() {
        return openingPrice;
    }

    public boolean isST() {
        return isST;
    }

    /**
     * Sets the special-treatment flag. Intended for the start-up loader only.
     */
    public void setST(boolean isST) {
        this.isST = isST;
    }

    @Override
    public String toString() {
        return "Stock[" + symbol + ", opening=" + openingPrice + ", ST=" + isST + ']';
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Stock stock)) {
            return false;
        }
        return symbol.equals(stock.symbol);
    }

    @Override
    public int hashCode() {
        return Objects.hash(symbol);
    }
}
