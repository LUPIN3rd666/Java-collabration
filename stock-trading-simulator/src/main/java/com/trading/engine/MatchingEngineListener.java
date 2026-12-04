package com.trading.engine;

import com.trading.model.Order;
import com.trading.model.Trade;

/**
 * Receives market events produced by the {@link MatchingEngine}.
 *
 * <p>Listeners are invoked <strong>after</strong> the engine has released its
 * lock, so a listener may call back into the engine (for example to take a
 * snapshot) without risking a deadlock. A listener must still return quickly:
 * slow work should be handed to another thread.</p>
 */
public interface MatchingEngineListener {

    /**
     * Called for every accepted order, before its trades are reported.
     */
    default void onOrderAccepted(Order order) {
        // optional
    }

    /**
     * Called once per execution, in execution order.
     */
    default void onTrade(Trade trade) {
        // optional
    }

    /**
     * Called when a resting order is withdrawn.
     */
    default void onOrderCancelled(Order order) {
        // optional
    }

    /**
     * Called when a submission is refused before it becomes an order.
     *
     * <p>The rejection carries the attempt id, the raw inputs and the
     * structured reason, so an audit log can persist {@code REJECTED} rows.</p>
     */
    default void onOrderRejected(OrderRejection rejection) {
        // optional
    }

    /**
     * Called when the last traded price of a symbol changes.
     */
    default void onPriceChanged(String symbol, double newPrice) {
        // optional
    }
}
