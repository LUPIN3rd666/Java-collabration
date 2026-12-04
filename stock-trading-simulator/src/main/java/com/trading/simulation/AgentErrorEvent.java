package com.trading.simulation;

import java.util.Objects;

/**
 * One strategy failure observed by the simulation loop.
 *
 * <p>The event is produced at most once per agent and tick. It carries the
 * counters after the failure, so a CSV row can be understood without joining
 * other files.</p>
 */
public final class AgentErrorEvent {

    private final int tick;
    private final String agentId;
    private final String exceptionType;
    private final String message;
    private final int consecutiveErrors;
    private final int totalErrors;
    private final boolean halted;

    public AgentErrorEvent(int tick, String agentId, String exceptionType, String message,
                           int consecutiveErrors, int totalErrors, boolean halted) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        this.tick = tick;
        this.agentId = Objects.requireNonNull(agentId, "agentId");
        this.exceptionType = exceptionType == null ? "" : exceptionType;
        this.message = message == null ? "" : message;
        this.consecutiveErrors = consecutiveErrors;
        this.totalErrors = totalErrors;
        this.halted = halted;
    }

    public int getTick() {
        return tick;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getExceptionType() {
        return exceptionType;
    }

    public String getMessage() {
        return message;
    }

    public int getConsecutiveErrors() {
        return consecutiveErrors;
    }

    public int getTotalErrors() {
        return totalErrors;
    }

    public boolean isHalted() {
        return halted;
    }

    @Override
    public String toString() {
        return "tick " + tick + " " + agentId + " " + exceptionType
                + ": " + message + " (consecutive=" + consecutiveErrors
                + ", total=" + totalErrors + ", halted=" + halted + ')';
    }
}
