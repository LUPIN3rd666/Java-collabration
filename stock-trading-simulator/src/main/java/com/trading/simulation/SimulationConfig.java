package com.trading.simulation;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.BlackSwanPlan;
import com.trading.model.FeeSchedule;
import com.trading.strategy.LlmSnapshotOptions;
import com.trading.strategy.StrategyFactory;

import java.util.List;

/**
 * Cached, immutable parameters of one simulation run.
 *
 * <p>Built once from {@link AppConfig} when the runner starts. The tick loop
 * reads only this object (and the per-agent {@link Agent} state); it never
 * reloads {@code config.properties}.</p>
 *
 * <p>The context limits below are deliberate token-efficiency choices: a
 * strategy receives at most {@link #getHistoryLimit()} recent prices and
 * {@link #DEPTH_LEVELS} book levels, not a full market dump. The history limit
 * starts at {@link #HISTORY_LIMIT} and grows only when a configured strategy
 * explicitly needs a longer fixed window (for example RSI with period 14 needs
 * 15 prices).</p>
 */
public final class SimulationConfig {

    /** Default/minimum number of recent prices kept per symbol. */
    public static final int HISTORY_LIMIT = 8;

    /** Book levels per side exposed to strategies. */
    public static final int DEPTH_LEVELS = 3;

    private final int ticksPerDay;
    private final boolean cancelBeforeDecide;
    private final List<BlackSwanPlan> blackSwanPlans;
    private final double priceBoundPercent;
    private final FeeSchedule feeSchedule;
    private final LlmSnapshotOptions snapshotOptions;
    private final long randomSeed;
    private final int historyLimit;
    private final boolean marketSnapshotEnabled;
    private final int marketSnapshotInterval;

    private SimulationConfig(int ticksPerDay,
                             boolean cancelBeforeDecide,
                             List<BlackSwanPlan> blackSwanPlans,
                             double priceBoundPercent,
                             FeeSchedule feeSchedule,
                             LlmSnapshotOptions snapshotOptions,
                             long randomSeed,
                             int historyLimit,
                             boolean marketSnapshotEnabled,
                             int marketSnapshotInterval) {
        this.ticksPerDay = ticksPerDay;
        this.cancelBeforeDecide = cancelBeforeDecide;
        this.blackSwanPlans = List.copyOf(blackSwanPlans);
        this.priceBoundPercent = priceBoundPercent;
        this.feeSchedule = feeSchedule;
        this.snapshotOptions = snapshotOptions;
        this.randomSeed = randomSeed;
        this.historyLimit = historyLimit;
        this.marketSnapshotEnabled = marketSnapshotEnabled;
        this.marketSnapshotInterval = marketSnapshotInterval;
    }

    public static SimulationConfig from(AppConfig config) {
        int historyLimit = HISTORY_LIMIT;
        for (AgentConfig agent : config.getAgents()) {
            historyLimit = Math.max(historyLimit,
                    StrategyFactory.historyRequirement(agent));
        }

        return new SimulationConfig(
                config.getTicksPerDay(),
                config.isCancelBeforeDecide(),
                config.getBlackSwanPlans(),
                config.getPriceBoundPercent(),
                config.getFeeSchedule(),
                new LlmSnapshotOptions(config.isCompactLlmSnapshot(), config.getLlmTopGainers()),
                config.getRandomSeed(),
                historyLimit,
                config.isMarketSnapshotEnabled(),
                config.getMarketSnapshotInterval());
    }

    public int getTicksPerDay() {
        return ticksPerDay;
    }

    public boolean isCancelBeforeDecide() {
        return cancelBeforeDecide;
    }

    /**
     * @return all scheduled black-swan events, in configuration order
     */
    public List<BlackSwanPlan> getBlackSwanPlans() {
        return blackSwanPlans;
    }

    /**
     * Compatibility accessor for callers that only need the first plan.
     *
     * @return first scheduled black-swan event, or {@code null} when disabled
     */
    public BlackSwanPlan getBlackSwanPlan() {
        return blackSwanPlans.isEmpty() ? null : blackSwanPlans.get(0);
    }

    public double getPriceBoundPercent() {
        return priceBoundPercent;
    }

    public FeeSchedule getFeeSchedule() {
        return feeSchedule;
    }

    public LlmSnapshotOptions getSnapshotOptions() {
        return snapshotOptions;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    public int getDepthLevels() {
        return DEPTH_LEVELS;
    }

    public boolean isMarketSnapshotEnabled() {
        return marketSnapshotEnabled;
    }

    /**
     * @return sampling interval in ticks; {@code <= 0} disables sampling
     */
    public int getMarketSnapshotInterval() {
        return marketSnapshotInterval;
    }

    @Override
    public String toString() {
        return "SimulationConfig[ticksPerDay=" + ticksPerDay
                + ", cancelBeforeDecide=" + cancelBeforeDecide
                + ", blackSwanPlans=" + blackSwanPlans
                + ", snapshotOptions=" + snapshotOptions
                + ", historyLimit=" + historyLimit
                + ", marketSnapshot=" + marketSnapshotEnabled + "/" + marketSnapshotInterval
                + ", depthLevels=" + DEPTH_LEVELS + ']';
    }
}
