package com.trading.strategy;

/**
 * Decision a strategy wants the engine to carry out on the next tick.
 */
public enum Action {

    /** Open a long position. */
    BUY,

    /** Reduce a position. */
    SELL,

    /** Withdraw one of the agent's own resting orders. */
    CANCEL,

    /** Do nothing this tick. */
    HOLD
}
