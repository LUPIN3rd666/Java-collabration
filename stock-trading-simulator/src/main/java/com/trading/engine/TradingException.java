package com.trading.engine;

/**
 * Raised when an order cannot be accepted, or when an operation is not allowed.
 *
 * <p>The {@link Reason} lets callers (console, GUI, tests) react without parsing
 * message strings.</p>
 */
public class TradingException extends RuntimeException {

    /**
     * Machine-readable cause of the failure.
     */
    public enum Reason {
        UNKNOWN_TRADER,
        UNKNOWN_SYMBOL,
        INVALID_PRICE,
        INVALID_QUANTITY,
        PRICE_LIMIT_EXCEEDED,
        INSUFFICIENT_CASH,
        INSUFFICIENT_SHARES,
        ORDER_NOT_FOUND,
        ORDER_NOT_OWNED,
        ORDER_NOT_ACTIVE,
        DUPLICATE_TRADER,
        INVALID_ARGUMENT
    }

    private final Reason reason;

    public TradingException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public TradingException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
