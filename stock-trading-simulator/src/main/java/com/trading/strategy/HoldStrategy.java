package com.trading.strategy;

/**
 * No-op strategy used by MANUAL desks.
 *
 * <p>The simulation runner never asks a MANUAL agent for a decision; this
 * placeholder only satisfies the {@link TradingStrategy} contract so a manual
 * desk still has a stable strategy name in configuration, logs and the UI.</p>
 */
public final class HoldStrategy implements TradingStrategy {

    public static final String NAME = "hold";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        return OrderIntent.hold("manual desk; waiting for user order");
    }
}
