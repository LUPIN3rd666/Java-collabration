package com.trading.model;

/**
 * Life cycle of an order inside the matching engine.
 */
public enum OrderStatus {

    /** Accepted by the engine and not matched yet. */
    NEW,

    /** At least one trade has been executed, but shares remain. */
    PARTIALLY_FILLED,

    /** Fully executed. */
    FILLED,

    /** Withdrawn by the trader before being fully executed. */
    CANCELLED,

    /** Refused by the engine (validation failure). */
    REJECTED;

    /**
     * @return {@code true} while the order can still be matched or cancelled
     */
    public boolean isActive() {
        return this == NEW || this == PARTIALLY_FILLED;
    }
}
