package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.metrics.EquityPoint;
import com.trading.model.AgentType;
import com.trading.model.TraderKind;
import com.trading.strategy.TradingStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runtime state of one trading agent.
 *
 * <p>{@link AgentConfig} is immutable configuration loaded once at startup;
 * this class adds the mutable decision clock. The simulation loop only asks
 * {@link #isDecisionDue(int)} and calls {@link #markDecided(int)}, so the
 * per-agent interval never requires reading a file or parsing properties during
 * the tick loop.</p>
 */
public final class Agent {

    /** Runtime health of an agent. */
    public enum Status {
        /** The agent may decide normally. */
        NORMAL,
        /** Consecutive failures reached the threshold; the agent no longer trades. */
        HALTED
    }

    private final AgentConfig config;
    private final TradingStrategy strategy;
    private final boolean cancelBeforeDecide;

    private Status status = Status.NORMAL;
    private int totalErrors;
    private int consecutiveErrors;
    private String haltReason;

    /** Per-tick equity, recorded after matching and valuation. */
    private final List<EquityPoint> equityHistory = new ArrayList<>();

    /**
     * Tick of the last strategy call. Starts at 0, so an agent with interval 3
     * first decides at tick 3 and then at 6, 9, ...
     */
    private int lastDecideTick;

    public Agent(AgentConfig config, TradingStrategy strategy) {
        this(config, strategy, config.isCancelBeforeDecide());
    }

    public Agent(AgentConfig config, TradingStrategy strategy, boolean cancelBeforeDecide) {
        this.config = Objects.requireNonNull(config, "config");
        this.strategy = Objects.requireNonNull(strategy, "strategy");
        this.cancelBeforeDecide = cancelBeforeDecide;
    }

    public String getId() {
        return config.getId();
    }

    public AgentType getType() {
        return config.getType();
    }

    /**
     * @return trading-desk role (MANUAL / STRATEGY / LLM) used by the GUI
     */
    public TraderKind getTraderKind() {
        return config.getTraderKind();
    }

    public AgentConfig getConfig() {
        return config;
    }

    public TradingStrategy getStrategy() {
        return strategy;
    }

    public int getDecideIntervalTick() {
        return config.getDecideIntervalTick();
    }

    /**
     * @return consecutive failures that trigger {@link Status#HALTED}
     */
    public int getMaxConsecutiveErrors() {
        return config.getMaxConsecutiveErrors();
    }

    public synchronized Status getStatus() {
        return status;
    }

    public synchronized boolean isHalted() {
        return status == Status.HALTED;
    }

    public synchronized int getTotalErrors() {
        return totalErrors;
    }

    public synchronized int getConsecutiveErrors() {
        return consecutiveErrors;
    }

    /**
     * @return reason recorded at the transition to HALTED, or {@code null}
     */
    public synchronized String getHaltReason() {
        return haltReason;
    }

    /**
     * Records a successful decision and clears the consecutive-failure streak.
     */
    public synchronized void recordDecisionSuccess() {
        consecutiveErrors = 0;
    }

    /**
     * Records a failed decision.
     *
     * @param tick          tick at which the failure happened
     * @param exceptionType short exception type
     * @param summary       already truncated message
     * @return {@code true} when this failure caused the transition to HALTED
     */
    public synchronized boolean recordDecisionFailure(int tick, String exceptionType,
                                                      String summary) {
        totalErrors++;
        consecutiveErrors++;
        if (status == Status.NORMAL
                && consecutiveErrors >= config.getMaxConsecutiveErrors()) {
            status = Status.HALTED;
            haltReason = "tick " + tick + ": " + exceptionType + ": " + summary;
            return true;
        }
        return false;
    }

    /**
     * Moves this agent to HALTED with an explicit reason.
     *
     * <p>Used by the runner when a strategy reports its own fatal condition
     * (for example the LLM failure threshold). Idempotent.</p>
     *
     * @param reason human-readable cause
     * @return {@code true} when this call changed the state
     */
    public synchronized boolean halt(String reason) {
        if (status == Status.HALTED) {
            return false;
        }
        status = Status.HALTED;
        haltReason = reason == null || reason.isBlank() ? "halted by strategy" : reason;
        return true;
    }

    /**
     * @return whether this agent cancels its own resting orders before each
     *         strategy decision; cached at start-up
     */
    public boolean isCancelBeforeDecide() {
        return cancelBeforeDecide;
    }

    public synchronized int getLastDecideTick() {
        return lastDecideTick;
    }

    /**
     * @return {@code true} when {@code tick - lastDecideTick >= interval}
     */
    public synchronized boolean isDecisionDue(int tick) {
        return tick - lastDecideTick >= config.getDecideIntervalTick();
    }

    /**
     * Records that the strategy was evaluated at this tick. The clock advances
     * even if the strategy later throws, so a broken agent is not retried on
     * every tick.
     */
    public synchronized void markDecided(int tick) {
        lastDecideTick = tick;
    }

    /**
     * @return the earliest tick at which this agent may decide again
     */
    public synchronized int getNextDecisionTick() {
        return lastDecideTick + config.getDecideIntervalTick();
    }

    /**
     * Records the end-of-tick equity used by drawdown, Sharpe and turnover
     * metrics. Called for every agent, including HALTED ones.
     */
    public synchronized void recordEquity(int tick, double equity) {
        equityHistory.add(new EquityPoint(tick, equity));
    }

    /**
     * @return immutable copy of the per-tick equity history
     */
    public synchronized List<EquityPoint> getEquityHistory() {
        return List.copyOf(equityHistory);
    }

    /**
     * Clears history so a new simulation run starts a fresh equity curve.
     */
    public synchronized void clearEquityHistory() {
        equityHistory.clear();
    }

    /**
     * Resets all run-scoped state: health, error counters, halt reason, the
     * decision clock and the equity history. Accounts and strategy objects are
     * kept; this is called by the runner before each new run so metrics and
     * HALTED state cannot leak across runs.
     */
    public synchronized void resetRuntimeState() {
        status = Status.NORMAL;
        totalErrors = 0;
        consecutiveErrors = 0;
        haltReason = null;
        lastDecideTick = 0;
        equityHistory.clear();
        strategy.resetRuntimeState();
    }

    @Override
    public String toString() {
        return getId() + "[" + getType() + "/" + getTraderKind() + ", status=" + getStatus()
                + ", errors=" + getTotalErrors() + "/" + getConsecutiveErrors()
                + ", interval=" + getDecideIntervalTick()
                + ", cancelBeforeDecide=" + cancelBeforeDecide
                + ", lastDecideTick=" + getLastDecideTick()
                + ", equityPoints=" + getEquityHistory().size() + ']';
    }
}
