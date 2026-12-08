package com.trading.strategy;

import com.trading.config.AgentConfig;
import com.trading.config.RiskControlConfig;
import com.trading.config.StrategyParameters;
import com.trading.llm.LlmServices;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Creates strategies by their configuration name.
 *
 * <p>This is the extension point for the advanced version: an {@code llm}
 * strategy can be added here without touching the engine or the simulation
 * loop.</p>
 *
 * <p>The factory applies two start-up-only concerns:</p>
 * <ul>
 *   <li>it passes the cached {@link StrategyParameters} to the strategies that
 *       need them (mean reversion and RSI);</li>
 *   <li>it wraps the base strategy in {@link RiskControlWrapper} when the
 *       agent has risk control enabled.</li>
 * </ul>
 *
 * <pre>
 * StrategyFactory.create(agentConfig, seed, bound)
 *   risk disabled, base random       -&gt; random
 *   risk enabled,  base rsi          -&gt; risk(rsi)
 * </pre>
 */
public final class StrategyFactory {

    private static final List<String> AVAILABLE = List.of(
            HoldStrategy.NAME,
            RandomStrategy.NAME,
            MomentumStrategy.NAME,
            MeanReversionStrategy.NAME,
            RsiStrategy.NAME,
            GridStrategy.NAME,
            MarketMakerStrategy.NAME,
            "llm");

    private StrategyFactory() {
    }

    /**
     * Creates a plain strategy by name with default strategy parameters and
     * without the risk decorator.
     *
     * @param name              strategy name, case-insensitive
     * @param seed              random seed (keeps runs reproducible)
     * @param priceBoundPercent maximum quote distance from the last price
     * @return a fresh strategy instance
     * @throws IllegalArgumentException for an unknown name
     */
    public static TradingStrategy create(String name, long seed, double priceBoundPercent) {
        return createBase(name, "anonymous", seed, priceBoundPercent,
                StrategyParameters.defaults(), null, null);
    }

    /**
     * Creates a plain strategy by name with explicit parameters.
     */
    public static TradingStrategy create(String name, long seed, double priceBoundPercent,
                                         StrategyParameters parameters) {
        return createBase(name, "anonymous", seed, priceBoundPercent,
                Objects.requireNonNull(parameters, "parameters"), null, null);
    }

    /**
     * Creates the strategy described by an agent configuration, using its
     * cached strategy parameters and wrapping it in {@link RiskControlWrapper}
     * when risk control is enabled.
     *
     * @param agentConfig       immutable agent configuration
     * @param seed              random seed (keeps runs reproducible)
     * @param priceBoundPercent maximum quote distance from the last price
     * @return a plain strategy or a risk-wrapped strategy
     */
    public static TradingStrategy create(AgentConfig agentConfig, long seed,
                                         double priceBoundPercent) {
        return create(agentConfig, seed, priceBoundPercent, null);
    }

    /**
     * Creates the strategy described by an agent configuration, including the
     * shared LLM runtime when the agent is an LLM desk.
     *
     * @param agentConfig       immutable agent configuration
     * @param seed              random seed (keeps runs reproducible)
     * @param priceBoundPercent maximum quote distance from the last price
     * @param llmServices       shared LLM client/telemetry, may be {@code null}
     *                          for non-LLM tests
     * @return a plain strategy or a risk-wrapped strategy
     */
    public static TradingStrategy create(AgentConfig agentConfig, long seed,
                                         double priceBoundPercent, LlmServices llmServices) {
        Objects.requireNonNull(agentConfig, "agentConfig");
        TradingStrategy base = createBase(agentConfig.getStrategyName(),
                agentConfig.getId(), seed, priceBoundPercent,
                agentConfig.getStrategyParameters(), agentConfig, llmServices);

        RiskControlConfig risk = agentConfig.getRiskConfig();
        if (!risk.isEnabled()) {
            return base;
        }
        return new RiskControlWrapper(agentConfig.getId(), base, risk);
    }

    /**
     * Number of recent prices a strategy needs from the context.
     *
     * <p>Used once at start-up by the runner to size the bounded history. A
     * return value of {@code 0} means the strategy does not need history.</p>
     */
    public static int historyRequirement(AgentConfig agentConfig) {
        Objects.requireNonNull(agentConfig, "agentConfig");
        String key = normalize(agentConfig.getStrategyName());
        StrategyParameters parameters = agentConfig.getStrategyParameters();
        return switch (key) {
            case MeanReversionStrategy.NAME -> parameters.getMeanReversionWindow();
            case RsiStrategy.NAME -> parameters.getRsiPeriod() + 1;
            case MomentumStrategy.NAME -> Math.max(1, agentConfig.getIntParam(
                    StrategyDefaults.KEY_MA_LONG, StrategyDefaults.MA_LONG));
            case GridStrategy.NAME -> Math.max(0,
                    agentConfig.getIntParam("grid.atr.period", 0) + 1);
            default -> 0;
        };
    }

    /**
     * @return names accepted by the name-based factory methods
     */
    public static List<String> available() {
        return AVAILABLE;
    }

    private static TradingStrategy createBase(String name, String agentId, long seed,
                                              double priceBoundPercent,
                                              StrategyParameters parameters,
                                              AgentConfig agentConfig,
                                              LlmServices llmServices) {
        String key = normalize(name);
        return switch (key) {
            case HoldStrategy.NAME -> new HoldStrategy();
            case RandomStrategy.NAME -> createRandom(agentConfig, seed, priceBoundPercent);
            case MomentumStrategy.NAME -> createMomentum(agentConfig);
            case MeanReversionStrategy.NAME -> new MeanReversionStrategy(
                    parameters.getMeanReversionWindow(),
                    parameters.getMeanReversionThresholdPercent(),
                    agentConfig.getDoubleParam("mean.reversion.std.multiplier", 0.0),
                    agentConfig.getIntParam("mean.reversion.min.band.ticks", 0));
            case RsiStrategy.NAME -> new RsiStrategy(
                    parameters.getRsiPeriod(),
                    parameters.getRsiOverbought(),
                    parameters.getRsiOversold());
            case GridStrategy.NAME -> new GridStrategy(agentId,
                    parameters.getGridQuantity(),
                    parameters.getGridStepPercent(),
                    parameters.getGridMaxLevels(),
                    parameters.getGridLowerPercent(),
                    parameters.getGridUpperPercent(),
                    agentConfig.getIntParam("grid.atr.period", 0),
                    agentConfig.getDoubleParam("grid.atr.multiplier", 1.0),
                    agentConfig.getIntParam("grid.tick.multiple", 0),
                    agentConfig.getDoubleParam("grid.min.step.percent", 0.0),
                    agentConfig.getIntParam("grid.requote.ticks", 0),
                    agentConfig.getDoubleParam("grid.max.cash.fraction", 1.0));
            case MarketMakerStrategy.NAME -> new MarketMakerStrategy(
                    parameters.getMarketMakerQuantity(),
                    parameters.getMarketMakerSpreadPercent(),
                    parameters.getMarketMakerRequoteTicks());
            case "llm" -> {
                if (llmServices == null || agentConfig == null) {
                    throw new IllegalArgumentException(
                            "LLM strategy requires the shared LLM runtime");
                }
                yield llmServices.createStrategy(agentConfig);
            }
            default -> throw new IllegalArgumentException(
                    "Unknown strategy '" + name + "'. Available: " + AVAILABLE);
        };
    }

    /**
     * Builds the random strategy from the agent's effective parameter map,
     * falling back to {@link StrategyDefaults} for a name-only factory call.
     */
    private static RandomStrategy createRandom(AgentConfig agent, long seed,
                                               double priceBoundPercent) {
        int maxBuyLots = intParam(agent, StrategyDefaults.KEY_RANDOM_MAX_BUY_LOTS,
                StrategyDefaults.RANDOM_MAX_BUY_LOTS);
        int maxSellLots = intParam(agent, StrategyDefaults.KEY_RANDOM_MAX_SELL_LOTS,
                StrategyDefaults.RANDOM_MAX_SELL_LOTS);
        double deviation = doubleParam(agent, StrategyDefaults.KEY_RANDOM_NO_BOOK_DEVIATION,
                StrategyDefaults.RANDOM_NO_BOOK_DEVIATION);
        return new RandomStrategy(seed, priceBoundPercent,
                maxBuyLots, maxSellLots, deviation);
    }

    /**
     * Builds the moving-average strategy from the agent's effective parameter
     * map. The constructor enforces period, threshold, sizing and fraction
     * ranges, so a bad value fails at start-up rather than at the first tick.
     */
    private static MomentumStrategy createMomentum(AgentConfig agent) {
        int shortWindow = intParam(agent, StrategyDefaults.KEY_MA_SHORT,
                StrategyDefaults.MA_SHORT);
        int longWindow = intParam(agent, StrategyDefaults.KEY_MA_LONG,
                StrategyDefaults.MA_LONG);
        double buyThreshold = doubleParam(agent, StrategyDefaults.KEY_BUY_THRESHOLD,
                StrategyDefaults.BUY_THRESHOLD);
        double sellThreshold = doubleParam(agent, StrategyDefaults.KEY_SELL_THRESHOLD,
                StrategyDefaults.SELL_THRESHOLD);
        double positionFraction = doubleParam(agent, StrategyDefaults.KEY_POSITION_FRACTION,
                StrategyDefaults.POSITION_FRACTION);
        int maxBuyLots = intParam(agent, StrategyDefaults.KEY_MAX_BUY_LOTS,
                StrategyDefaults.MAX_BUY_LOTS);
        int maxSellQuantity = intParam(agent, StrategyDefaults.KEY_MAX_SELL_QUANTITY,
                StrategyDefaults.MAX_SELL_QUANTITY);
        return new MomentumStrategy(shortWindow, longWindow, buyThreshold, sellThreshold,
                positionFraction, maxBuyLots, maxSellQuantity);
    }

    private static int intParam(AgentConfig agent, String key, int defaultValue) {
        return agent == null ? defaultValue : agent.getIntParam(key, defaultValue);
    }

    private static double doubleParam(AgentConfig agent, String key, double defaultValue) {
        return agent == null ? defaultValue : agent.getDoubleParam(key, defaultValue);
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
