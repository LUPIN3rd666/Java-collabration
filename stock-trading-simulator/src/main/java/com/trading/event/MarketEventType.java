package com.trading.event;

/**
 * Type of an exogenous market event injected into the simulation.
 */
public enum MarketEventType {

    /** A sharp price gap in one stock, or in the whole market when the symbol is {@code ALL}. */
    BLACK_SWAN,

    /** A market-wide liquidity / macro shock applied to every stock. */
    MACRO_SHOCK
}
