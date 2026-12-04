package com.trading.config;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Declarative description of one market participant, loaded from
 * {@code config.properties} once at startup.
 *
 * <p>The decision interval and the cancel-before-decide flag are part of the
 * agent's permanent configuration. The loader resolves the per-agent flag
 * against the global default, and the resulting boolean is cached inside the
 * runtime {@code Agent}.</p>
 *
 * <p>{@link RiskControlConfig} is resolved at the same time. When it is
 * enabled, {@code StrategyFactory} wraps the base strategy in a
 * {@code RiskControlWrapper}; the tick loop only sees the resulting strategy.</p>
 */
public final class AgentConfig {

    /** Default number of consecutive strategy failures before an agent halts. */
    public static final int DEFAULT_MAX_CONSECUTIVE_ERRORS = 3;

    private final String id;
    private final AgentType type;
    private final TraderKind traderKind;
    private final double initialCash;
    private final Map<String, Integer> initialHoldings;
    private final String strategyName;
    private final int decideIntervalTick;
    private final boolean cancelBeforeDecide;
    private final int maxConsecutiveErrors;
    private final RiskControlConfig riskConfig;
    private final StrategyParameters strategyParameters;
    private final Map<String, String> globalStrategyParams;
    private final Map<String, String> agentStrategyParams;
    private final Map<String, String> effectiveStrategyParams;

    /**
     * Creates an agent that decides on every tick and keeps its resting orders.
     */
    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName) {
        this(id, type, initialCash, initialHoldings, strategyName, 1, false);
    }

    /**
     * Creates an agent with an explicit decision interval and the default
     * cancel-before-decide value {@code false}.
     */
    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick) {
        this(id, type, initialCash, initialHoldings, strategyName, decideIntervalTick, false);
    }

    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide) {
        this(id, type, initialCash, initialHoldings, strategyName,
                decideIntervalTick, cancelBeforeDecide, RiskControlConfig.disabled());
    }

    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide,
                       RiskControlConfig riskConfig) {
        this(id, type, initialCash, initialHoldings, strategyName,
                decideIntervalTick, cancelBeforeDecide, riskConfig,
                StrategyParameters.defaults());
    }

    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide,
                       RiskControlConfig riskConfig,
                       StrategyParameters strategyParameters) {
        this(id, type, initialCash, initialHoldings, strategyName,
                decideIntervalTick, cancelBeforeDecide, riskConfig, strategyParameters,
                Map.of(), Map.of());
    }

    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide,
                       RiskControlConfig riskConfig,
                       StrategyParameters strategyParameters,
                       Map<String, String> globalStrategyParams,
                       Map<String, String> agentStrategyParams) {
        this(id, type, initialCash, initialHoldings, strategyName,
                decideIntervalTick, cancelBeforeDecide, riskConfig, strategyParameters,
                globalStrategyParams, agentStrategyParams,
                DEFAULT_MAX_CONSECUTIVE_ERRORS);
    }

    /**
     * Full constructor with the generic strategy-parameter layer and the
     * per-agent error threshold.
     *
     * @param globalStrategyParams defaults from {@code strategy.*}
     * @param agentStrategyParams  per-agent overrides from
     *                             {@code agent.<id>.strategy.*}
     * @param maxConsecutiveErrors consecutive strategy failures before HALTED
     */
    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide,
                       RiskControlConfig riskConfig,
                       StrategyParameters strategyParameters,
                       Map<String, String> globalStrategyParams,
                       Map<String, String> agentStrategyParams,
                       int maxConsecutiveErrors) {
        this(id, type, initialCash, initialHoldings, strategyName,
                decideIntervalTick, cancelBeforeDecide, riskConfig, strategyParameters,
                globalStrategyParams, agentStrategyParams, maxConsecutiveErrors,
                TraderKind.defaultFor(type));
    }

    /**
     * Full constructor including the trading-desk role.
     *
     * @param traderKind UI role; when omitted the legacy constructor derives it
     *                   from {@code type} ({@code HUMAN -> MANUAL},
     *                   {@code AI -> STRATEGY})
     */
    public AgentConfig(String id, AgentType type, double initialCash,
                       Map<String, Integer> initialHoldings, String strategyName,
                       int decideIntervalTick, boolean cancelBeforeDecide,
                       RiskControlConfig riskConfig,
                       StrategyParameters strategyParameters,
                       Map<String, String> globalStrategyParams,
                       Map<String, String> agentStrategyParams,
                       int maxConsecutiveErrors,
                       TraderKind traderKind) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.traderKind = Objects.requireNonNull(traderKind, "traderKind");
        if (initialCash < 0) {
            throw new IllegalArgumentException("Initial cash must be >= 0 for " + id);
        }
        if (decideIntervalTick < 1) {
            throw new IllegalArgumentException(
                    "Decision interval must be >= 1 for " + id + ": " + decideIntervalTick);
        }
        if (maxConsecutiveErrors < 1) {
            throw new IllegalArgumentException(
                    "maxConsecutiveErrors must be >= 1 for " + id + ": " + maxConsecutiveErrors);
        }
        this.initialCash = initialCash;
        this.initialHoldings = Collections.unmodifiableMap(new LinkedHashMap<>(initialHoldings));
        this.strategyName = Objects.requireNonNull(strategyName, "strategyName");
        this.decideIntervalTick = decideIntervalTick;
        this.cancelBeforeDecide = cancelBeforeDecide;
        this.maxConsecutiveErrors = maxConsecutiveErrors;
        this.riskConfig = Objects.requireNonNull(riskConfig, "riskConfig");
        this.strategyParameters = Objects.requireNonNull(strategyParameters, "strategyParameters");
        this.globalStrategyParams = Collections.unmodifiableMap(
                new LinkedHashMap<>(globalStrategyParams == null ? Map.of() : globalStrategyParams));
        this.agentStrategyParams = Collections.unmodifiableMap(
                new LinkedHashMap<>(agentStrategyParams == null ? Map.of() : agentStrategyParams));

        Map<String, String> merged = new LinkedHashMap<>(this.globalStrategyParams);
        merged.putAll(this.agentStrategyParams);
        this.effectiveStrategyParams = Collections.unmodifiableMap(merged);
    }

    public String getId() {
        return id;
    }

    public AgentType getType() {
        return type;
    }

    /**
     * @return trading-desk role used by the GUI for permissions and labels
     */
    public TraderKind getTraderKind() {
        return traderKind;
    }

    /**
     * @return experiment family shown in the leaderboard type column
     */
    public com.trading.model.TraderType getTraderType() {
        return com.trading.model.TraderType.from(traderKind, strategyName);
    }

    public double getInitialCash() {
        return initialCash;
    }

    /**
     * @return shares granted at bootstrap time, symbol to quantity
     */
    public Map<String, Integer> getInitialHoldings() {
        return initialHoldings;
    }

    public String getStrategyName() {
        return strategyName;
    }

    /**
     * @return number of ticks between two strategy decisions for this agent
     */
    public int getDecideIntervalTick() {
        return decideIntervalTick;
    }

    /**
     * @return consecutive strategy failures that trigger HALTED
     */
    public int getMaxConsecutiveErrors() {
        return maxConsecutiveErrors;
    }

    /**
     * @return whether this agent cancels its own resting orders before each
     *         decision; resolved from the per-agent override or the global
     *         default at start-up
     */
    public boolean isCancelBeforeDecide() {
        return cancelBeforeDecide;
    }

    /**
     * @return cached risk-control parameters; {@link RiskControlConfig#disabled()}
     *         when this agent trades without the decorator
     */
    public RiskControlConfig getRiskConfig() {
        return riskConfig;
    }

    /**
     * @return whether the strategy should be wrapped in {@code RiskControlWrapper}
     */
    public boolean isRiskEnabled() {
        return riskConfig.isEnabled();
    }

    /**
     * @return cached mean-reversion / RSI parameters used by the strategy factory
     */
    public StrategyParameters getStrategyParameters() {
        return strategyParameters;
    }

    /**
     * @return global {@code strategy.*} defaults, unmodified
     */
    public Map<String, String> getGlobalStrategyParams() {
        return globalStrategyParams;
    }

    /**
     * @return per-agent {@code agent.<id>.strategy.*} overrides, unmodified
     */
    public Map<String, String> getAgentStrategyParams() {
        return agentStrategyParams;
    }

    /**
     * @return the effective parameter map: global defaults overridden by the
     *         per-agent values, immutable
     */
    public Map<String, String> getStrategyParams() {
        return effectiveStrategyParams;
    }

    /**
     * Alias of {@link #getStrategyParams()}.
     */
    public Map<String, String> getEffectiveStrategyParams() {
        return effectiveStrategyParams;
    }

    /**
     * Reads a string strategy parameter. The lookup order is:
     * per-agent override, global {@code strategy.*} default, caller default.
     *
     * @throws ConfigException when the key is present but blank
     */
    public String getStringParam(String key, String defaultValue) {
        String raw = rawParam(key);
        if (raw == null) {
            return defaultValue;
        }
        if (raw.isBlank()) {
            throw configError(key, raw, "must not be blank");
        }
        return raw.trim();
    }

    /**
     * Reads an integer strategy parameter.
     *
     * @throws ConfigException when the value is missing (default is returned),
     *                         blank, or not a valid integer
     */
    public int getIntParam(String key, int defaultValue) {
        String raw = rawParam(key);
        if (raw == null) {
            return defaultValue;
        }
        if (raw.isBlank()) {
            throw configError(key, raw, "must not be blank");
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw configError(key, raw, "is not an integer");
        }
    }

    /**
     * Reads a double strategy parameter.
     *
     * @throws ConfigException when the value is blank, not a finite number
     */
    public double getDoubleParam(String key, double defaultValue) {
        String raw = rawParam(key);
        if (raw == null) {
            return defaultValue;
        }
        if (raw.isBlank()) {
            throw configError(key, raw, "must not be blank");
        }
        double value;
        try {
            value = Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw configError(key, raw, "is not a number");
        }
        if (!Double.isFinite(value)) {
            throw configError(key, raw, "must be finite");
        }
        return value;
    }

    /**
     * Reads a boolean strategy parameter. Accepts true/false, 1/0, yes/no and
     * on/off, case-insensitively.
     *
     * @throws ConfigException when the value is blank or not a recognised boolean
     */
    public boolean getBoolParam(String key, boolean defaultValue) {
        String raw = rawParam(key);
        if (raw == null) {
            return defaultValue;
        }
        String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (value) {
            case "true", "1", "yes", "y", "on" -> true;
            case "false", "0", "no", "n", "off" -> false;
            default -> throw configError(key, raw, "is not a boolean");
        };
    }

    private String rawParam(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Strategy parameter key must not be blank");
        }
        return effectiveStrategyParams.get(key);
    }

    private ConfigException configError(String key, String value, String problem) {
        String source = agentStrategyParams.containsKey(key) ? "agent override" : "global default";
        return new ConfigException("Agent '" + id + "': strategy parameter '" + key
                + "' (from " + source + ") " + problem + ": '" + value + "'");
    }

    @Override
    public String toString() {
        return id + "[" + type + ", kind=" + traderKind + ", cash=" + initialCash
                + ", shares=" + initialHoldings + ", strategy=" + strategyName
                + ", interval=" + decideIntervalTick
                + ", maxConsecutiveErrors=" + maxConsecutiveErrors
                + ", cancelBeforeDecide=" + cancelBeforeDecide
                + ", risk=" + riskConfig.isEnabled()
                + ", params=" + strategyParameters + ']';
    }
}
