package com.trading.model;

import java.util.Locale;

/**
 * One aggregated price level of the order book ("100 shares at 175.50").
 *
 * <p>Aggregation is what a real depth chart shows: the total quantity available
 * at a price, not the individual orders.</p>
 */
public final class DepthLevel {

    private final double price;
    private final int quantity;
    private final int orderCount;

    public DepthLevel(double price, int quantity, int orderCount) {
        this.price = price;
        this.quantity = quantity;
        this.orderCount = orderCount;
    }

    public double getPrice() {
        return price;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getOrderCount() {
        return orderCount;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "%.2f x %d (%d orders)", price, quantity, orderCount);
    }
}
