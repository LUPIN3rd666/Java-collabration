package com.trading.strategy;

import com.trading.model.Side;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable projection of one resting order owned by the agent.
 *
 * <p>The live {@code Order} object is mutable and belongs to the engine; a
 * strategy only needs identity, side, price and remaining quantity. Copying
 * those four fields keeps the LLM prompt small and prevents accidental
 * cross-thread mutation.</p>
 */
public final class ActiveOrderView {

    private final long orderId;
    private final String symbol;
    private final Side side;
    private final double price;
    private final int remainingQuantity;

    public ActiveOrderView(long orderId, String symbol, Side side, double price,
                           int remainingQuantity) {
        this.orderId = orderId;
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.side = Objects.requireNonNull(side, "side");
        this.price = price;
        this.remainingQuantity = remainingQuantity;
    }

    public long getOrderId() {
        return orderId;
    }

    public String getSymbol() {
        return symbol;
    }

    public Side getSide() {
        return side;
    }

    public double getPrice() {
        return price;
    }

    public int getRemainingQuantity() {
        return remainingQuantity;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "#%d %s %s %d @ %.2f",
                orderId, symbol, side, remainingQuantity, price);
    }
}
