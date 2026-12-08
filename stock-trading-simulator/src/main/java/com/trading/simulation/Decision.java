package com.trading.simulation;

import com.trading.strategy.OrderIntent;

import java.util.Objects;

/**
 * Outcome of one agent slot in a tick.
 *
 * <p>A decision can be skipped because the agent's personal
 * {@code decideIntervalTick} has not elapsed. A skip does not touch the
 * agent's existing resting orders; they keep matching in the book.</p>
 */
public final class Decision {

    private final String agentId;
    private final OrderIntent intent;
    private final boolean accepted;
    private final String detail;
    private final boolean skipped;

    public Decision(String agentId, OrderIntent intent, boolean accepted, String detail) {
        this(agentId, intent, accepted, detail, false);
    }

    private Decision(String agentId, OrderIntent intent, boolean accepted,
                     String detail, boolean skipped) {
        this.agentId = Objects.requireNonNull(agentId, "agentId");
        this.intent = Objects.requireNonNull(intent, "intent");
        this.accepted = accepted;
        this.detail = detail == null ? "" : detail;
        this.skipped = skipped;
    }

    /**
     * Creates a decision that was not evaluated because the agent is between
     * decision ticks.
     */
    public static Decision skipped(String agentId, String detail) {
        return new Decision(agentId, OrderIntent.hold("waiting for next decision tick"),
                true, detail, true);
    }

    public String getAgentId() {
        return agentId;
    }

    public OrderIntent getIntent() {
        return intent;
    }

    /**
     * @return {@code false} when the engine rejected the order (for example not
     *         enough cash); the market keeps running in that case
     */
    public boolean isAccepted() {
        return accepted;
    }

    /**
     * @return {@code true} when the strategy was not called on this tick
     */
    public boolean isSkipped() {
        return skipped;
    }

    public String getDetail() {
        return detail;
    }

    @Override
    public String toString() {
        if (skipped) {
            return agentId + " -> IDLE (" + detail + ')';
        }
        return agentId + " -> " + intent + (accepted ? "" : " [rejected: " + detail + ']');
    }
}
