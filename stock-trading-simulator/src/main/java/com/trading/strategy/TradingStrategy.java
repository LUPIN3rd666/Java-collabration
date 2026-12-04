package com.trading.strategy;

import java.util.List;
import java.util.Map;

/**
 * A pluggable trading policy.
 *
 * <p>Every agent owns one strategy. The simulation asks each strategy for its
 * intents on every decision tick and hands them to the matching engine, which
 * performs all validation. New policies (moving averages, random walk,
 * LLM-based reasoning) only need to implement this interface; no engine change
 * is required.</p>
 *
 * <p>{@link #decide(StrategyContext)} returns one intent; a strategy that wants
 * to trade several symbols in the same decision can override
 * {@link #decideAll(StrategyContext)} and return a batch. The default keeps the
 * original single-intent contract, so existing strategies stay compatible.</p>
 */
public interface TradingStrategy {

    /**
     * @return a short unique name, e.g. {@code random} or {@code momentum}
     */
    String getName();

    /**
     * Decides what to do on the current tick.
     *
     * <p>Implementations must not mutate the engine. Returning
     * {@link OrderIntent#hold(String)} is always allowed and is the correct
     * choice when there is no edge or not enough cash/holdings.</p>
     *
     * @param context immutable market and account snapshot
     * @return the order the agent wants to submit, or a HOLD intent
     */
    OrderIntent decide(StrategyContext context);

    /**
     * Batch variant for strategies that manage a multi-symbol portfolio.
     *
     * <p>The default delegates to {@link #decide(StrategyContext)} and wraps
     * the result, preserving the old one-order-per-decision behaviour. An LLM
     * or portfolio strategy may override this to return several
     * {@link OrderIntent}s for different symbols in the same tick.</p>
     *
     * @param context immutable full-market and account snapshot
     * @return zero or more intents; {@code null} or an empty list means HOLD
     */
    default List<OrderIntent> decideAll(StrategyContext context) {
        OrderIntent intent = decide(context);
        return intent == null ? List.of() : List.of(intent);
    }

    /**
     * Optional request to cancel this agent's resting orders before the next
     * decision.
     *
     * <p>The simulation runner calls this once per decision tick, before it
     * builds the {@link StrategyContext}. Returning {@code true} is equivalent
     * to enabling the global {@code strategy.cancel.before.decide} switch for
     * this tick, but lets a strategy decide when to refresh its quotes (for
     * example a passive market maker's requote interval).</p>
     *
     * <p>Implementations must be cheap and must not call the engine. The
     * default is {@code false}; decorators that wrap a strategy should forward
     * this call to their delegate.</p>
     *
     * @param tick 1-based simulation tick
     * @return {@code true} to cancel this agent's resting orders before deciding
     */
    default boolean shouldCancelOwnOrders(int tick) {
        return false;
    }

    /**
     * Clears run-scoped internal state before a new simulation run.
     *
     * <p>Stateless strategies keep the default no-op. Stateful strategies
     * (cooldowns, grid levels, market-maker requote clocks, RNG) must reset
     * here so that a second run is an independent experiment. The runner calls
     * this through {@code Agent.resetRuntimeState()}.</p>
     */
    default void resetRuntimeState() {
        // stateless by default
    }

    /**
     * Notification that the runner accepted an intent (a resting order, a
     * cancellation, or an explicit HOLD/WAIT).
     *
     * <p>Stateful strategies can use this to clear a failure streak only after
     * a decision actually reached the engine. The LLM agent does this so a
     * successful parse that is then blocked by risk control does not reset its
     * failure counter.</p>
     *
     * @param tick   1-based simulation tick
     * @param intent accepted intent
     */
    default void onIntentAccepted(int tick, OrderIntent intent) {
        // optional
    }

    /**
     * Called once after every agent has acted in a tick and the engine has the
     * complete per-symbol volume.
     *
     * <p>The LLM agent updates its 5m/15m OHLCV bars here, not during its own
     * decision, so every LLM sees the full tick volume regardless of the
     * shuffled decision order. Local strategies keep the no-op default.</p>
     *
     * @param tick    1-based simulation tick
     * @param prices  last traded price per symbol
     * @param volumes shares executed in the completed tick per symbol
     */
    default void onTickComplete(int tick, Map<String, Double> prices,
                                Map<String, Long> volumes) {
        // optional
    }

    /**
     * Strategy-owned health flag.
     *
     * <p>An asynchronous strategy (the LLM agent) may discover a fatal problem
     * between two decision ticks. Returning a reason here lets the simulation
     * runner move the owning {@code Agent} to HALTED without throwing on the
     * tick thread and without changing the engine. Synchronous strategies keep
     * the default {@code null}.</p>
     *
     * @return halt reason, or {@code null} while the strategy is healthy
     */
    default String getHaltReason() {
        return null;
    }

    /**
     * @return {@code true} when this strategy has halted itself
     */
    default boolean isHalted() {
        return getHaltReason() != null;
    }
}
