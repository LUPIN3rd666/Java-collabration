package com.trading.model;

/**
 * Kind of market participant.
 */
public enum AgentType {

    /** A trading account controlled by a person through the user interface. */
    HUMAN,

    /** A trading account driven automatically by a {@code TradingStrategy}. */
    AI
}
