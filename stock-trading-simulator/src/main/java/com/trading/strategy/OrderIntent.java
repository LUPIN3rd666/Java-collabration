package com.trading.strategy;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable order proposal returned by a {@link TradingStrategy}.
 *
 * <p>An intent is not an order: the engine still validates price, quantity,
 * cash and holdings. Keeping the two separate means a strategy cannot corrupt
 * the book, no matter how buggy it is.</p>
 *
 * <p>Iteration 7 adds {@link Action#CANCEL}: an agent may withdraw one of its
 * own resting orders by id. The simulation runner dispatches that action to
 * {@code MatchingEngine.cancelOrder(orderId, agentId)}, so ownership and
 * active-order checks stay exactly where they were.</p>
 */
public final class OrderIntent {

    private final Action action;
    private final String symbol;
    private final double price;
    private final int quantity;
    private final long orderId;
    private final String rationale;

    private OrderIntent(Action action, String symbol, double price, int quantity,
                        long orderId, String rationale) {
        this.action = Objects.requireNonNull(action, "action");
        this.symbol = symbol;
        this.price = price;
        this.quantity = quantity;
        this.orderId = orderId;
        this.rationale = rationale == null ? "" : rationale;
    }

    public static OrderIntent hold(String rationale) {
        return new OrderIntent(Action.HOLD, null, 0.0, 0, 0L, rationale);
    }

    public static OrderIntent buy(String symbol, double price, int quantity, String rationale) {
        return order(Action.BUY, symbol, price, quantity, rationale);
    }

    public static OrderIntent sell(String symbol, double price, int quantity, String rationale) {
        return order(Action.SELL, symbol, price, quantity, rationale);
    }

    /**
     * Requests cancellation of one of the agent's own resting orders.
     *
     * @param orderId  id of the resting order
     * @param rationale short explanation
     */
    public static OrderIntent cancel(long orderId, String rationale) {
        if (orderId <= 0) {
            throw new IllegalArgumentException("Cancel intent needs a positive order id.");
        }
        return new OrderIntent(Action.CANCEL, null, 0.0, 0, orderId, rationale);
    }

    private static OrderIntent order(Action action, String symbol, double price, int quantity,
                                     String rationale) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Order intent needs a symbol.");
        }
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new IllegalArgumentException("Order intent price must be positive: " + price);
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Order intent quantity must be positive: " + quantity);
        }
        return new OrderIntent(action, symbol, price, quantity, 0L, rationale);
    }

    public Action getAction() {
        return action;
    }

    public String getSymbol() {
        return symbol;
    }

    public double getPrice() {
        return price;
    }

    public int getQuantity() {
        return quantity;
    }

    /**
     * @return id of the order to cancel, or {@code 0} for other actions
     */
    public long getOrderId() {
        return orderId;
    }

    /**
     * @return short human-readable explanation, used for the console ticker and
     *         the AI "thought" feed
     */
    public String getRationale() {
        return rationale;
    }

    /**
     * @return {@code true} only for BUY and SELL; cancellation and HOLD are not
     *         new exchange orders
     */
    public boolean isOrder() {
        return action == Action.BUY || action == Action.SELL;
    }

    public boolean isCancel() {
        return action == Action.CANCEL;
    }

    @Override
    public String toString() {
        return switch (action) {
            case HOLD -> "HOLD (" + rationale + ')';
            case CANCEL -> "CANCEL #" + orderId + " (" + rationale + ')';
            case BUY, SELL -> String.format(Locale.US, "%s %s %d @ %.2f (%s)",
                    action, symbol, quantity, price, rationale);
        };
    }
}
