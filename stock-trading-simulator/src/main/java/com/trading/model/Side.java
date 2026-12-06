package com.trading.model;

/**
 * Direction of a trading order.
 */
public enum Side {

    /** Buy side: the trader wants to acquire shares. */
    BUY,

    /** Sell side: the trader wants to dispose of shares. */
    SELL;

    /**
     * @return the opposite side of the book
     */
    public Side opposite() {
        return this == BUY ? SELL : BUY;
    }
}
