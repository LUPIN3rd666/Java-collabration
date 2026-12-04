package com.trading.config;

import java.util.Locale;

/**
 * Immutable risk-control parameters of one agent.
 *
 * <p>All values are resolved once by {@link ConfigLoader} and cached inside
 * {@link AgentConfig}; the tick loop never reads {@code config.properties}
 * again. The defaults are deliberately conservative but not restrictive enough
 * to stop a normal simulation:</p>
 *
 * <ul>
 *   <li>{@code maxTotalPositionPercent}: maximum stock exposure as a share of
 *       current equity;</li>
 *   <li>{@code maxSymbolPositionPercent}: maximum exposure to one symbol as a
 *       share of current equity;</li>
 *   <li>{@code stopLossPercent}: unrealized loss that triggers a liquidity
 *       exit;</li>
 *   <li>{@code cooldownTicks} and {@code maxFillsPerWindow}: anti-churn
 *       controls measured in simulation ticks.</li>
 * </ul>
 */
public final class RiskControlConfig {

    public static final double DEFAULT_MAX_TOTAL_POSITION_PERCENT = 80.0;
    public static final double DEFAULT_MAX_SYMBOL_POSITION_PERCENT = 30.0;
    public static final double DEFAULT_STOP_LOSS_PERCENT = 8.0;
    public static final int DEFAULT_COOLDOWN_TICKS = 2;
    public static final int DEFAULT_MAX_FILLS_PER_WINDOW = 4;
    public static final int DEFAULT_FILL_WINDOW_TICKS = 10;

    private static final RiskControlConfig DISABLED = new RiskControlConfig(
            false,
            DEFAULT_MAX_TOTAL_POSITION_PERCENT,
            DEFAULT_MAX_SYMBOL_POSITION_PERCENT,
            DEFAULT_STOP_LOSS_PERCENT,
            DEFAULT_COOLDOWN_TICKS,
            DEFAULT_MAX_FILLS_PER_WINDOW,
            DEFAULT_FILL_WINDOW_TICKS);

    private final boolean enabled;
    private final double maxTotalPositionPercent;
    private final double maxSymbolPositionPercent;
    private final double stopLossPercent;
    private final int cooldownTicks;
    private final int maxFillsPerWindow;
    private final int fillWindowTicks;

    /**
     * @param enabled                   whether the decorator is active
     * @param maxTotalPositionPercent   stock exposure cap, percent of equity
     * @param maxSymbolPositionPercent  per-symbol exposure cap, percent of equity
     * @param stopLossPercent           unrealized loss threshold, percent
     * @param cooldownTicks             ticks to wait after a fill before trading again
     * @param maxFillsPerWindow         maximum fills allowed in the sliding window
     * @param fillWindowTicks           length of the sliding fill window, in ticks
     */
    public RiskControlConfig(boolean enabled,
                             double maxTotalPositionPercent,
                             double maxSymbolPositionPercent,
                             double stopLossPercent,
                             int cooldownTicks,
                             int maxFillsPerWindow,
                             int fillWindowTicks) {
        requirePercent(maxTotalPositionPercent, "max total position percent");
        requirePercent(maxSymbolPositionPercent, "max symbol position percent");
        if (!(stopLossPercent >= 0) || stopLossPercent > 100 || !Double.isFinite(stopLossPercent)) {
            throw new IllegalArgumentException(
                    "stop loss percent must be in [0, 100]: " + stopLossPercent);
        }
        if (cooldownTicks < 0) {
            throw new IllegalArgumentException("cooldown ticks must be >= 0: " + cooldownTicks);
        }
        if (maxFillsPerWindow < 1) {
            throw new IllegalArgumentException(
                    "max fills per window must be >= 1: " + maxFillsPerWindow);
        }
        if (fillWindowTicks < 1) {
            throw new IllegalArgumentException(
                    "fill window ticks must be >= 1: " + fillWindowTicks);
        }

        this.enabled = enabled;
        this.maxTotalPositionPercent = maxTotalPositionPercent;
        this.maxSymbolPositionPercent = maxSymbolPositionPercent;
        this.stopLossPercent = stopLossPercent;
        this.cooldownTicks = cooldownTicks;
        this.maxFillsPerWindow = maxFillsPerWindow;
        this.fillWindowTicks = fillWindowTicks;
    }

    /**
     * @return the shared disabled configuration (defaults, wrapper off)
     */
    public static RiskControlConfig disabled() {
        return DISABLED;
    }

    /**
     * @return a copy of this configuration with a different enabled flag
     */
    public RiskControlConfig withEnabled(boolean newEnabled) {
        return new RiskControlConfig(newEnabled, maxTotalPositionPercent,
                maxSymbolPositionPercent, stopLossPercent, cooldownTicks,
                maxFillsPerWindow, fillWindowTicks);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public double getMaxTotalPositionPercent() {
        return maxTotalPositionPercent;
    }

    public double getMaxSymbolPositionPercent() {
        return maxSymbolPositionPercent;
    }

    public double getStopLossPercent() {
        return stopLossPercent;
    }

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    public int getMaxFillsPerWindow() {
        return maxFillsPerWindow;
    }

    public int getFillWindowTicks() {
        return fillWindowTicks;
    }

    private static void requirePercent(double value, String what) {
        if (!(value > 0) || value > 100 || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be in (0, 100]: " + value);
        }
    }

    @Override
    public String toString() {
        return String.format(Locale.US,
                "RiskControlConfig[enabled=%s, total=%.1f%%, symbol=%.1f%%, stopLoss=%.1f%%, "
                        + "cooldown=%d ticks, maxFills=%d/%d ticks]",
                enabled, maxTotalPositionPercent, maxSymbolPositionPercent, stopLossPercent,
                cooldownTicks, maxFillsPerWindow, fillWindowTicks);
    }
}
