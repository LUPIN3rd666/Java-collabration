package com.trading.simulation;

/**
 * Receives one event per failed agent decision.
 *
 * <p>The simulation loop guarantees at most one callback per agent and tick,
 * so implementations do not need their own de-duplication.</p>
 */
@FunctionalInterface
public interface AgentErrorListener {

    void onAgentError(AgentErrorEvent event);
}
