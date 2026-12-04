package com.trading.simulation;

import com.trading.model.Trade;

import java.util.List;

/**
 * Observer for the progress of a simulation run.
 *
 * <p>The console uses it to print one block per tick; a JavaFX front end can
 * use it to append rows to a table. All callbacks happen on the thread running
 * the simulation, so a UI implementation must marshal to its own thread.</p>
 */
public interface SimulationCallback {

    /**
     * Called after every agent has had the chance to act in a tick.
     *
     * @param tick      1-based tick number
     * @param total     total number of ticks requested
     * @param decisions decisions taken in this tick, in execution order
     * @param trades    trades executed in this tick
     */
    default void onTick(int tick, int total, List<Decision> decisions, List<Trade> trades) {
        // optional
    }

    /**
     * Called after the last tick of a simulated trading day.
     *
     * <p>At this point the engine has already cancelled every resting order,
     * released the T+1 shares and moved {@code preClose} to the last traded
     * price, so a UI can refresh the price band and the accounts.</p>
     *
     * @param tick            tick at which the day ended
     * @param day             1-based trading-day number
     * @param cancelledOrders resting orders cancelled by the rollover
     */
    default void onDayRollover(int tick, int day, int cancelledOrders) {
        // optional
    }

    /**
     * Called once the last tick has been processed.
     */
    default void onFinished(SimulationReport report) {
        // optional
    }
}
