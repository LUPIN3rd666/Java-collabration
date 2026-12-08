package com.trading.engine;

import com.trading.model.OrderStatus;
import com.trading.model.Side;

import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Immutable record of a submission that the engine refused.
 *
 * <p>Rejected submissions never become {@code Order} objects, but they still
 * need an audit trail: {@code orders.csv} persists them with status
 * {@code REJECTED} and the structured reason. The engine assigns the same
 * monotonic order-id sequence to attempts, so accepted and rejected rows are
 * uniquely identifiable.</p>
 */
public final class OrderRejection {

    private final long orderId;
    private final String traderId;
    private final String symbol;
    private final Side side;
    private final double price;
    private final int quantity;
    private final TradingException.Reason reason;
    private final String message;
    private final String rationale;
    private final LocalDateTime timestamp;

    public OrderRejection(long orderId, String traderId, String symbol, Side side,
                          double price, int quantity, TradingException.Reason reason,
                          String message, String rationale, LocalDateTime timestamp) {
        this.orderId = orderId;
        this.traderId = traderId;
        this.symbol = symbol;
        this.side = side;
        this.price = price;
        this.quantity = quantity;
        this.reason = reason;
        this.message = message == null ? "" : message;
        this.rationale = rationale == null ? "" : rationale;
        this.timestamp = timestamp == null ? LocalDateTime.now() : timestamp;
    }

    public long getOrderId() {
        return orderId;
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

    public TradingException.Reason getReason() {
        return reason;
    }

    public String getMessage() {
        return message;
    }

    /**
     * @return structured {@code key=value;...} reason, bounded to 500 characters
     */
    public String getRationale() {
        return rationale;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public OrderStatus getStatus() {
        return OrderStatus.REJECTED;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "#%d %s %s %d @ %.2f REJECTED (%s: %s)",
                orderId, traderId, side, quantity, price, reason, message);
    }
}
