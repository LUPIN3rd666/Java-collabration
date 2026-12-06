package com.trading.model;

import java.util.Locale;
import java.util.Objects;

/**
 * A limit order submitted to the matching engine.
 *
 * <p>Identity fields ({@code id}, {@code traderId}, {@code symbol}, {@code side},
 * {@code price}, {@code quantity}, {@code sequence}) never change after the order
 * has been created. Only the executed quantity and the status are updated while
 * the order is being matched.</p>
 *
 * <p>The {@code sequence} number is assigned by the engine and implements the
 * <em>time priority</em> rule: when two orders sit at the same price, the one with
 * the smaller sequence number is executed first.</p>
 */
public final class Order {

    private final long id;
    private final String traderId;
    private final String symbol;
    private final Side side;
    private final double price;
    private final int quantity;
    private final long sequence;
    private final String rationale;

    private int filledQuantity;
    private OrderStatus status = OrderStatus.NEW;

    public Order(long id, String traderId, String symbol, Side side,
                 double price, int quantity, long sequence) {
        this(id, traderId, symbol, side, price, quantity, sequence, "");
    }

    public Order(long id, String traderId, String symbol, Side side,
                 double price, int quantity, long sequence, String rationale) {
        this.id = id;
        this.traderId = Objects.requireNonNull(traderId, "traderId");
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.side = Objects.requireNonNull(side, "side");
        this.price = price;
        this.quantity = quantity;
        this.sequence = sequence;
        this.rationale = Rationale.truncate(rationale == null ? "" : rationale);
    }

    /**
     * @return structured {@code key=value;...} explanation persisted in
     *         {@code orders.csv}; empty when the caller supplied none
     */
    public String getRationale() {
        return rationale;
    }

    public long getId() {
        return id;
    }

    public String getTraderId() {
        return traderId;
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

    public int getQuantity() {
        return quantity;
    }

    public long getSequence() {
        return sequence;
    }

    public int getFilledQuantity() {
        return filledQuantity;
    }

    public OrderStatus getStatus() {
        return status;
    }

    /**
     * @return shares that still have to be matched
     */
    public int getRemainingQuantity() {
        return quantity - filledQuantity;
    }

    /**
     * @return {@code true} while the order can still be matched or cancelled
     */
    public boolean isActive() {
        return status.isActive();
    }

    /**
     * Books an execution of {@code executedQuantity} shares against this order.
     *
     * <p>Package-visible on purpose: only the matching engine may fill orders.</p>
     *
     * @param executedQuantity shares executed in this step, positive and
     *                         not greater than {@link #getRemainingQuantity()}
     */
    public void fill(int executedQuantity) {
        if (executedQuantity <= 0 || executedQuantity > getRemainingQuantity()) {
            throw new IllegalArgumentException(
                    "Invalid execution quantity: " + executedQuantity
                            + " for order " + id + " with " + getRemainingQuantity() + " remaining");
        }
        filledQuantity += executedQuantity;
        status = filledQuantity == quantity ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED;
    }

    /**
     * Marks the order as cancelled. Only the unfilled part is cancelled.
     */
    public void cancel() {
        if (!isActive()) {
            throw new IllegalStateException("Order " + id + " is not active: " + status);
        }
        status = OrderStatus.CANCELLED;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "#%d %s %s %d @ %.2f (%s)",
                id, traderId, side, quantity, price, status);
    }
}
