package com.trading.strategy;

/**
 * Optional callback for strategies that want to know when the risk decorator
 * blocks one of their intents.
 *
 * <p>The LLM agent uses this to count "high-frequency risk interception" toward
 * its halt threshold, as required by iteration 7. Local strategies can ignore
 * it.</p>
 */
public interface RiskBlockAware {

    /**
     * @param tick   1-based simulation tick
     * @param reason human-readable rule that blocked the intent
     */
    void onRiskBlocked(int tick, String reason);
}
