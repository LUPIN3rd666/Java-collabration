package com.trading.ui.javafx.service;

import com.trading.ui.javafx.service.RunState;

/**
 * Published on the UI event bus whenever the run state changes.
 */
public final class RunStateEvent {

    private final RunState state;
    private final String traceId;
    private final int tick;
    private final int steps;

    public RunStateEvent(RunState state, String traceId, int tick, int steps) {
        this.state = state;
        this.traceId = traceId;
        this.tick = tick;
        this.steps = steps;
    }

    public RunState getState() {
        return state;
    }

    public String getTraceId() {
        return traceId;
    }

    public int getTick() {
        return tick;
    }

    public int getSteps() {
        return steps;
    }

    @Override
    public String toString() {
        return "RunStateEvent[" + state + ", trace=" + traceId
                + ", tick=" + tick + '/' + steps + ']';
    }
}
