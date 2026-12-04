package com.trading.model;

import java.util.Locale;

/**
 * Strategy family shown in the leaderboard and used by the experiment report.
 *
 * <p>{@link TraderKind} answers "what may the operator do" (manual order entry
 * or not), while this enum answers "which experiment group does the agent
 * belong to". The iteration-7 trader pool is configured per family, so one
 * column can compare MANUAL, RANDOM, MOMENTUM, MEAN_REVERSION, GRID, RSI and
 * LLM on the same equity axis.</p>
 */
public enum TraderType {

    /** Human desk; orders come from the GUI or console, never from a strategy. */
    MANUAL,

    /** Uniform random quoting baseline. */
    RANDOM,

    /** Moving-average crossover. */
    MOMENTUM,

    /** Deviation from a fixed-window moving average. */
    MEAN_REVERSION,

    /** Fixed-step grid. */
    GRID,

    /** Cutler RSI overbought/oversold. */
    RSI,

    /** Async large-language-model agent. */
    LLM,

    /** Any strategy not in the experiment list (for example market making). */
    OTHER;

    /**
     * Classifies an agent from its desk role and configured strategy name.
     *
     * <p>The {@code risk(...)} decorator is unwrapped, so
     * {@code risk(momentum)} is still MOMENTUM. A MANUAL desk always reports
     * MANUAL regardless of the placeholder strategy assigned to it.</p>
     *
     * @param kind         desk role
     * @param strategyName configured strategy name, possibly wrapped
     * @return the experiment family, never {@code null}
     */
    public static TraderType from(TraderKind kind, String strategyName) {
        if (kind == TraderKind.MANUAL) {
            return MANUAL;
        }
        String name = unwrap(strategyName);
        if (kind == TraderKind.LLM || name.equals("llm")) {
            return LLM;
        }
        return switch (name) {
            case "random" -> RANDOM;
            case "momentum" -> MOMENTUM;
            case "mean-reversion" -> MEAN_REVERSION;
            case "grid" -> GRID;
            case "rsi" -> RSI;
            default -> OTHER;
        };
    }

    private static String unwrap(String strategyName) {
        String name = strategyName == null ? "" : strategyName.trim().toLowerCase(Locale.ROOT);
        while (name.startsWith("risk(") && name.endsWith(")")) {
            name = name.substring(5, name.length() - 1).trim();
        }
        return name;
    }
}
