package com.trading.config;

import com.trading.llm.LlmConfig;
import com.trading.model.FeeSchedule;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable configuration of a simulation run.
 */
public final class AppConfig {

    private final Map<String, Double> stocks;
    private final Set<String> stStocks;
    private final List<AgentConfig> agents;
    private final int simulationSteps;
    private final int ticksPerDay;
    private final long tickDelayMillis;
    private final double timeScale;
    private final double priceBoundPercent;
    private final FeeSchedule feeSchedule;
    private final boolean cancelBeforeDecide;
    private final List<BlackSwanPlan> blackSwanPlans;
    private final boolean compactLlmSnapshot;
    private final int llmTopGainers;
    private final boolean marketSnapshotEnabled;
    private final int marketSnapshotInterval;
    private final int metricsAnnualizationFactor;
    private final LlmConfig llmConfig;
    private final long randomSeed;
    private final Path outputDirectory;
    private final Path sourceFile;

    /**
     * Compatibility constructor: full-market LLM snapshot, top-10 gainers.
     */
    public AppConfig(Map<String, Double> stocks,
                     Set<String> stStocks,
                     List<AgentConfig> agents,
                     int simulationSteps,
                     int ticksPerDay,
                     long tickDelayMillis,
                     double timeScale,
                     double priceBoundPercent,
                     FeeSchedule feeSchedule,
                     boolean cancelBeforeDecide,
                     List<BlackSwanPlan> blackSwanPlans,
                     long randomSeed,
                     Path outputDirectory,
                     Path sourceFile) {
        this(stocks, stStocks, agents, simulationSteps, ticksPerDay, tickDelayMillis,
                timeScale, priceBoundPercent, feeSchedule, cancelBeforeDecide, blackSwanPlans,
                false, 10, randomSeed, outputDirectory, sourceFile);
    }

    public AppConfig(Map<String, Double> stocks,
                     Set<String> stStocks,
                     List<AgentConfig> agents,
                     int simulationSteps,
                     int ticksPerDay,
                     long tickDelayMillis,
                     double timeScale,
                     double priceBoundPercent,
                     FeeSchedule feeSchedule,
                     boolean cancelBeforeDecide,
                     List<BlackSwanPlan> blackSwanPlans,
                     boolean compactLlmSnapshot,
                     int llmTopGainers,
                     long randomSeed,
                     Path outputDirectory,
                     Path sourceFile) {
        this(stocks, stStocks, agents, simulationSteps, ticksPerDay, tickDelayMillis,
                timeScale, priceBoundPercent, feeSchedule, cancelBeforeDecide, blackSwanPlans,
                compactLlmSnapshot, llmTopGainers, randomSeed, outputDirectory, sourceFile,
                false, 0);
    }

    /**
     * Full constructor including the periodic market-snapshot options.
     *
     * @param marketSnapshotEnabled  whether {@code market_snapshot.csv} is written
     * @param marketSnapshotInterval sampling interval in ticks; {@code <= 0}
     *                               disables sampling even when enabled
     */
    public AppConfig(Map<String, Double> stocks,
                     Set<String> stStocks,
                     List<AgentConfig> agents,
                     int simulationSteps,
                     int ticksPerDay,
                     long tickDelayMillis,
                     double timeScale,
                     double priceBoundPercent,
                     FeeSchedule feeSchedule,
                     boolean cancelBeforeDecide,
                     List<BlackSwanPlan> blackSwanPlans,
                     boolean compactLlmSnapshot,
                     int llmTopGainers,
                     long randomSeed,
                     Path outputDirectory,
                     Path sourceFile,
                     boolean marketSnapshotEnabled,
                     int marketSnapshotInterval) {
        this(stocks, stStocks, agents, simulationSteps, ticksPerDay, tickDelayMillis,
                timeScale, priceBoundPercent, feeSchedule, cancelBeforeDecide, blackSwanPlans,
                compactLlmSnapshot, llmTopGainers, randomSeed, outputDirectory, sourceFile,
                marketSnapshotEnabled, marketSnapshotInterval, 252);
    }

    /**
     * Full constructor including the periodic market-snapshot options and the
     * annualization factor used by {@code MetricsCalculator}.
     *
     * @param marketSnapshotEnabled  whether {@code market_snapshot.csv} is written
     * @param marketSnapshotInterval sampling interval in ticks; {@code <= 0}
     *                               disables sampling even when enabled
     * @param metricsAnnualizationFactor periods per year for the Sharpe ratio,
     *                                   e.g. 252
     */
    public AppConfig(Map<String, Double> stocks,
                     Set<String> stStocks,
                     List<AgentConfig> agents,
                     int simulationSteps,
                     int ticksPerDay,
                     long tickDelayMillis,
                     double timeScale,
                     double priceBoundPercent,
                     FeeSchedule feeSchedule,
                     boolean cancelBeforeDecide,
                     List<BlackSwanPlan> blackSwanPlans,
                     boolean compactLlmSnapshot,
                     int llmTopGainers,
                     long randomSeed,
                     Path outputDirectory,
                     Path sourceFile,
                     boolean marketSnapshotEnabled,
                     int marketSnapshotInterval,
                     int metricsAnnualizationFactor) {
        this(stocks, stStocks, agents, simulationSteps, ticksPerDay, tickDelayMillis,
                timeScale, priceBoundPercent, feeSchedule, cancelBeforeDecide, blackSwanPlans,
                compactLlmSnapshot, llmTopGainers, randomSeed, outputDirectory, sourceFile,
                marketSnapshotEnabled, marketSnapshotInterval, metricsAnnualizationFactor,
                LlmConfig.defaults());
    }

    /**
     * Full constructor including the cached LLM settings.
     */
    public AppConfig(Map<String, Double> stocks,
                     Set<String> stStocks,
                     List<AgentConfig> agents,
                     int simulationSteps,
                     int ticksPerDay,
                     long tickDelayMillis,
                     double timeScale,
                     double priceBoundPercent,
                     FeeSchedule feeSchedule,
                     boolean cancelBeforeDecide,
                     List<BlackSwanPlan> blackSwanPlans,
                     boolean compactLlmSnapshot,
                     int llmTopGainers,
                     long randomSeed,
                     Path outputDirectory,
                     Path sourceFile,
                     boolean marketSnapshotEnabled,
                     int marketSnapshotInterval,
                     int metricsAnnualizationFactor,
                     LlmConfig llmConfig) {
        this.stocks = Collections.unmodifiableMap(new LinkedHashMap<>(stocks));
        this.stStocks = Collections.unmodifiableSet(Set.copyOf(stStocks));
        this.agents = List.copyOf(agents);
        if (simulationSteps < 1) {
            throw new IllegalArgumentException("simulationSteps must be >= 1");
        }
        if (ticksPerDay < 1) {
            throw new IllegalArgumentException("ticksPerDay must be >= 1");
        }
        if (llmTopGainers < 1) {
            throw new IllegalArgumentException("llmTopGainers must be >= 1");
        }
        if (marketSnapshotInterval < 0) {
            throw new IllegalArgumentException("marketSnapshotInterval must be >= 0");
        }
        if (metricsAnnualizationFactor < 1) {
            throw new IllegalArgumentException("metricsAnnualizationFactor must be >= 1");
        }
        this.simulationSteps = simulationSteps;
        this.ticksPerDay = ticksPerDay;
        this.tickDelayMillis = tickDelayMillis;
        this.timeScale = timeScale;
        this.priceBoundPercent = priceBoundPercent;
        this.feeSchedule = Objects.requireNonNull(feeSchedule, "feeSchedule");
        this.cancelBeforeDecide = cancelBeforeDecide;
        this.blackSwanPlans = List.copyOf(blackSwanPlans);
        this.compactLlmSnapshot = compactLlmSnapshot;
        this.llmTopGainers = llmTopGainers;
        this.marketSnapshotEnabled = marketSnapshotEnabled;
        this.marketSnapshotInterval = marketSnapshotInterval;
        this.metricsAnnualizationFactor = metricsAnnualizationFactor;
        this.llmConfig = Objects.requireNonNull(llmConfig, "llmConfig");
        this.randomSeed = randomSeed;
        this.outputDirectory = outputDirectory;
        this.sourceFile = sourceFile;
    }

    /**
     * @return symbol to opening price, in configuration order
     */
    public Map<String, Double> getStocks() {
        return stocks;
    }

    /**
     * @return symbols that follow the 5% ST price band
     */
    public Set<String> getStStocks() {
        return stStocks;
    }

    public boolean isStStock(String symbol) {
        return stStocks.contains(symbol);
    }

    public List<AgentConfig> getAgents() {
        return agents;
    }

    public int getSimulationSteps() {
        return simulationSteps;
    }

    /**
     * @return number of simulation ticks that make up one trading day
     */
    public int getTicksPerDay() {
        return ticksPerDay;
    }

    /**
     * @return a copy with a different simulated trading-day length
     */
    public AppConfig withTicksPerDay(int newTicksPerDay) {
        if (newTicksPerDay < 1) {
            throw new IllegalArgumentException("ticksPerDay must be >= 1");
        }
        return new AppConfig(stocks, stStocks, agents, simulationSteps, newTicksPerDay,
                tickDelayMillis, timeScale, priceBoundPercent, feeSchedule,
                cancelBeforeDecide, blackSwanPlans, compactLlmSnapshot, llmTopGainers,
                randomSeed, outputDirectory, sourceFile, marketSnapshotEnabled,
                marketSnapshotInterval, metricsAnnualizationFactor, llmConfig);
    }

    public long getTickDelayMillis() {
        return tickDelayMillis;
    }

    public double getTimeScale() {
        return timeScale;
    }

    /**
     * @return maximum distance between a strategy's limit price and the last
     *         price, in percent
     */
    public double getPriceBoundPercent() {
        return priceBoundPercent;
    }

    /**
     * @return commission, stamp-tax and transfer-fee rates
     */
    public FeeSchedule getFeeSchedule() {
        return feeSchedule;
    }

    /**
     * @return whether an agent cancels its own resting orders before each
     *         strategy decision
     */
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

    /**
     * @return whether the LLM prompt snapshot is trimmed to held/active/top-N
     *         symbols instead of the full market
     */
    public boolean isCompactLlmSnapshot() {
        return compactLlmSnapshot;
    }

    /**
     * @return number of top-gainer symbols kept in compact LLM snapshots
     */
    public int getLlmTopGainers() {
        return llmTopGainers;
    }

    /**
     * @return whether periodic market snapshots are enabled
     */
    public boolean isMarketSnapshotEnabled() {
        return marketSnapshotEnabled;
    }

    /**
     * @return sampling interval in ticks; {@code <= 0} disables sampling
     */
    public int getMarketSnapshotInterval() {
        return marketSnapshotInterval;
    }

    /**
     * @return periods per year used to annualize the Sharpe ratio
     */
    public int getMetricsAnnualizationFactor() {
        return metricsAnnualizationFactor;
    }

    /**
     * @return cached global LLM settings (endpoint, key, model, prompt, trigger)
     */
    public LlmConfig getLlmConfig() {
        return llmConfig;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    public Path getOutputDirectory() {
        return outputDirectory;
    }

    /**
     * @return file this configuration was loaded from, or {@code null} for the
     *         bundled default
     */
    public Path getSourceFile() {
        return sourceFile;
    }

    @Override
    public String toString() {
        return "AppConfig[stocks=" + stocks
                + ", st=" + stStocks
                + ", agents=" + agents.size()
                + ", steps=" + simulationSteps
                + ", ticksPerDay=" + ticksPerDay
                + ", cancelBeforeDecide=" + cancelBeforeDecide
                + ", blackSwanPlans=" + blackSwanPlans
                + ", compactLlmSnapshot=" + compactLlmSnapshot
                + ", llmTopGainers=" + llmTopGainers
                + ", marketSnapshot=" + marketSnapshotEnabled + "/" + marketSnapshotInterval
                + ", metricsAnnualizationFactor=" + metricsAnnualizationFactor
                + ", llm=" + llmConfig
                + ", fees=" + feeSchedule + ']';
    }
}
