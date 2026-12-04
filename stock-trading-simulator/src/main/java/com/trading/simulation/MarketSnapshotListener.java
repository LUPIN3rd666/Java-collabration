package com.trading.simulation;

/**
 * Receives periodic market snapshots after matching and valuation.
 *
 * <p>Called once per symbol per sampling tick. The listener must return
 * quickly; failures are isolated by the runner and never stop the simulation.</p>
 */
@FunctionalInterface
public interface MarketSnapshotListener {

    void onSnapshot(MarketSnapshotEvent snapshot);
}
