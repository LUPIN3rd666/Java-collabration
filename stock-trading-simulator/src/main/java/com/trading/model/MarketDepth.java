package com.trading.model;

import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot of one symbol's order book.
 *
 * <p>Snapshots are the recommended way to hand book state to a GUI or to a
 * strategy: they can be read without holding the engine lock and they cannot be
 * modified by the reader.</p>
 */
public final class MarketDepth {

    private final String symbol;
    private final double lastPrice;
    private final List<DepthLevel> bids;
    private final List<DepthLevel> asks;

    public MarketDepth(String symbol, double lastPrice,
                       List<DepthLevel> bids, List<DepthLevel> asks) {
        this.symbol = symbol;
        this.lastPrice = lastPrice;
        this.bids = Collections.unmodifiableList(bids);
        this.asks = Collections.unmodifiableList(asks);
    }

    public String getSymbol() {
        return symbol;
    }

    public double getLastPrice() {
        return lastPrice;
    }

    /**
     * @return bid levels, best (highest) price first
     */
    public List<DepthLevel> getBids() {
        return bids;
    }

    /**
     * @return ask levels, best (lowest) price first
     */
    public List<DepthLevel> getAsks() {
        return asks;
    }

    public boolean hasBestBid() {
        return !bids.isEmpty();
    }

    public boolean hasBestAsk() {
        return !asks.isEmpty();
    }

    /**
     * @return highest bid price, or {@link Double#NaN} when the bid side is empty
     */
    public double getBestBid() {
        return bids.isEmpty() ? Double.NaN : bids.get(0).getPrice();
    }

    /**
     * @return lowest ask price, or {@link Double#NaN} when the ask side is empty
     */
    public double getBestAsk() {
        return asks.isEmpty() ? Double.NaN : asks.get(0).getPrice();
    }

    /**
     * @return ask - bid, or {@link Double#NaN} when one side is empty
     */
    public double getSpread() {
        return hasBestBid() && hasBestAsk() ? getBestAsk() - getBestBid() : Double.NaN;
    }

    @Override
    public String toString() {
        return "MarketDepth[" + symbol + ", last=" + lastPrice
                + ", bids=" + bids + ", asks=" + asks + ']';
    }
}
