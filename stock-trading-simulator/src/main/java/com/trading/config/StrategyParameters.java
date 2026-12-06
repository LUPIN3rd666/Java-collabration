package com.trading.config;

import com.trading.model.TradingRules;

import java.util.Locale;

/**
 * Immutable strategy parameters for the built-in strategies.
 *
 * <p>All values are parsed once at start-up and cached inside
 * {@link AgentConfig}. The tick loop only reads these fields; no strategy ever
 * reloads a properties file.</p>
 *
 * <p>The same parameter object is carried by every agent, even when that agent
 * uses a strategy that ignores some of the fields. This keeps the configuration
 * model simple and lets a per-agent override change only the values that matter
 * for that agent's strategy.</p>
 *
 * <p>Both fixed windows are capped at {@link #MAX_WINDOW}. The runner sizes the
 * per-symbol price history from these values, so an unbounded configuration
 * would otherwise multiply memory and prompt size by the window length.</p>
 */
public final class StrategyParameters {

    /**
     * Hard upper bound for the SMA window and the RSI period.
     *
     * <p>1000 prices per symbol is already far beyond normal technical-analysis
     * windows and keeps the bounded context small; larger values are rejected at
     * start-up instead of silently allocating a huge history.</p>
     */
    public static final int MAX_WINDOW = 1000;

    public static final int DEFAULT_MEAN_REVERSION_WINDOW = 10;
    public static final double DEFAULT_MEAN_REVERSION_THRESHOLD_PERCENT = 2.0;

    public static final int DEFAULT_RSI_PERIOD = 14;
    public static final double DEFAULT_RSI_OVERBOUGHT = 70.0;
    public static final double DEFAULT_RSI_OVERSOLD = 30.0;

    public static final double DEFAULT_GRID_STEP_PERCENT = 1.0;
    public static final int DEFAULT_GRID_QUANTITY = 100;
    public static final int DEFAULT_GRID_MAX_LEVELS = 5;
    /**
     * Default lower grid boundary relative to the first observed price. -100%
     * is effectively "no extra bound"; the level limit still applies.
     */
    public static final double DEFAULT_GRID_LOWER_PERCENT = -100.0;
    /** Default upper grid boundary relative to the first observed price. */
    public static final double DEFAULT_GRID_UPPER_PERCENT = 100.0;

    public static final double DEFAULT_MARKET_MAKER_SPREAD_PERCENT = 0.4;
    public static final int DEFAULT_MARKET_MAKER_QUANTITY = 100;
    public static final int DEFAULT_MARKET_MAKER_REQUOTE_TICKS = 3;

    private static final StrategyParameters DEFAULTS = new StrategyParameters(
            DEFAULT_MEAN_REVERSION_WINDOW,
            DEFAULT_MEAN_REVERSION_THRESHOLD_PERCENT,
            DEFAULT_RSI_PERIOD,
            DEFAULT_RSI_OVERBOUGHT,
            DEFAULT_RSI_OVERSOLD,
            DEFAULT_GRID_STEP_PERCENT,
            DEFAULT_GRID_QUANTITY,
            DEFAULT_GRID_MAX_LEVELS,
            DEFAULT_GRID_LOWER_PERCENT,
            DEFAULT_GRID_UPPER_PERCENT,
            DEFAULT_MARKET_MAKER_SPREAD_PERCENT,
            DEFAULT_MARKET_MAKER_QUANTITY,
            DEFAULT_MARKET_MAKER_REQUOTE_TICKS);

    private final int meanReversionWindow;
    private final double meanReversionThresholdPercent;
    private final int rsiPeriod;
    private final double rsiOverbought;
    private final double rsiOversold;

    private final double gridStepPercent;
    private final int gridQuantity;
    private final int gridMaxLevels;
    private final double gridLowerPercent;
    private final double gridUpperPercent;

    private final double marketMakerSpreadPercent;
    private final int marketMakerQuantity;
    private final int marketMakerRequoteTicks;

    /**
     * Compatibility constructor using default grid and market-maker values.
     */
    public StrategyParameters(int meanReversionWindow,
                              double meanReversionThresholdPercent,
                              int rsiPeriod,
                              double rsiOverbought,
                              double rsiOversold) {
        this(meanReversionWindow, meanReversionThresholdPercent, rsiPeriod,
                rsiOverbought, rsiOversold,
                DEFAULT_GRID_STEP_PERCENT, DEFAULT_GRID_QUANTITY, DEFAULT_GRID_MAX_LEVELS,
                DEFAULT_GRID_LOWER_PERCENT, DEFAULT_GRID_UPPER_PERCENT,
                DEFAULT_MARKET_MAKER_SPREAD_PERCENT, DEFAULT_MARKET_MAKER_QUANTITY,
                DEFAULT_MARKET_MAKER_REQUOTE_TICKS);
    }

    /**
     * @param meanReversionWindow            price count in the SMA window,
     *                                       in [2, {@link #MAX_WINDOW}]
     * @param meanReversionThresholdPercent  deviation from the SMA that triggers a trade, in (0, 100)
     * @param rsiPeriod                      price-change count used by the RSI,
     *                                       in [2, {@link #MAX_WINDOW}]
     * @param rsiOverbought                  overbought threshold in (0, 100)
     * @param rsiOversold                    oversold threshold in (0, 100), lower than overbought
     * @param gridStepPercent                grid spacing as a percent of the base price, in (0, 100)
     * @param gridQuantity                   shares per grid order, a positive 100-share multiple
     * @param gridMaxLevels                  maximum absolute grid level away from the base
     * @param marketMakerSpreadPercent       total bid-ask spread around the reference price, in (0, 100)
     * @param marketMakerQuantity            shares per market-maker side, a positive 100-share multiple
     * @param marketMakerRequoteTicks        ticks between forced quote refreshes; 0 disables it
     */
    public StrategyParameters(int meanReversionWindow,
                              double meanReversionThresholdPercent,
                              int rsiPeriod,
                              double rsiOverbought,
                              double rsiOversold,
                              double gridStepPercent,
                              int gridQuantity,
                              int gridMaxLevels,
                              double marketMakerSpreadPercent,
                              int marketMakerQuantity,
                              int marketMakerRequoteTicks) {
        this(meanReversionWindow, meanReversionThresholdPercent, rsiPeriod,
                rsiOverbought, rsiOversold, gridStepPercent, gridQuantity, gridMaxLevels,
                DEFAULT_GRID_LOWER_PERCENT, DEFAULT_GRID_UPPER_PERCENT,
                marketMakerSpreadPercent, marketMakerQuantity, marketMakerRequoteTicks);
    }

    /**
     * Full constructor including the real grid price range.
     *
     * @param gridLowerPercent lower boundary relative to the first observed
     *                         price, in [-100, 0); -100 means "no extra bound"
     * @param gridUpperPercent upper boundary relative to the first observed
     *                         price, in (0, 100]; 100 means "no extra bound"
     */
    public StrategyParameters(int meanReversionWindow,
                              double meanReversionThresholdPercent,
                              int rsiPeriod,
                              double rsiOverbought,
                              double rsiOversold,
                              double gridStepPercent,
                              int gridQuantity,
                              int gridMaxLevels,
                              double gridLowerPercent,
                              double gridUpperPercent,
                              double marketMakerSpreadPercent,
                              int marketMakerQuantity,
                              int marketMakerRequoteTicks) {
        if (meanReversionWindow < 2 || meanReversionWindow > MAX_WINDOW) {
            throw new IllegalArgumentException(
                    "mean reversion window must be in [2, " + MAX_WINDOW + "]: "
                            + meanReversionWindow);
        }
        if (!(meanReversionThresholdPercent > 0)
                || meanReversionThresholdPercent >= 100
                || !Double.isFinite(meanReversionThresholdPercent)) {
            throw new IllegalArgumentException(
                    "mean reversion threshold must be in (0, 100): "
                            + meanReversionThresholdPercent);
        }
        if (rsiPeriod < 2 || rsiPeriod > MAX_WINDOW) {
            throw new IllegalArgumentException(
                    "RSI period must be in [2, " + MAX_WINDOW + "]: " + rsiPeriod);
        }
        requireThreshold(rsiOverbought, "RSI overbought");
        requireThreshold(rsiOversold, "RSI oversold");
        if (rsiOversold >= rsiOverbought) {
            throw new IllegalArgumentException(
                    "RSI oversold must be lower than overbought: "
                            + rsiOversold + " >= " + rsiOverbought);
        }
        requirePercent(gridStepPercent, "grid step percent");
        requireLotQuantity(gridQuantity, "grid quantity");
        if (gridMaxLevels < 1 || gridMaxLevels > 1000) {
            throw new IllegalArgumentException(
                    "grid max levels must be in [1, 1000]: " + gridMaxLevels);
        }
        if (!(gridLowerPercent >= -100) || gridLowerPercent >= 0
                || !Double.isFinite(gridLowerPercent)) {
            throw new IllegalArgumentException(
                    "grid lower percent must be in [-100, 0): " + gridLowerPercent);
        }
        if (!(gridUpperPercent > 0) || gridUpperPercent > 100
                || !Double.isFinite(gridUpperPercent)) {
            throw new IllegalArgumentException(
                    "grid upper percent must be in (0, 100]: " + gridUpperPercent);
        }
        if (gridLowerPercent >= gridUpperPercent) {
            throw new IllegalArgumentException(
                    "grid lower percent must be below upper percent: "
                            + gridLowerPercent + " >= " + gridUpperPercent);
        }
        requirePercent(marketMakerSpreadPercent, "market maker spread percent");
        requireLotQuantity(marketMakerQuantity, "market maker quantity");
        if (marketMakerRequoteTicks < 0 || marketMakerRequoteTicks > 1_000_000) {
            throw new IllegalArgumentException(
                    "market maker requote ticks must be in [0, 1000000]: "
                            + marketMakerRequoteTicks);
        }

        this.meanReversionWindow = meanReversionWindow;
        this.meanReversionThresholdPercent = meanReversionThresholdPercent;
        this.rsiPeriod = rsiPeriod;
        this.rsiOverbought = rsiOverbought;
        this.rsiOversold = rsiOversold;
        this.gridStepPercent = gridStepPercent;
        this.gridQuantity = gridQuantity;
        this.gridMaxLevels = gridMaxLevels;
        this.gridLowerPercent = gridLowerPercent;
        this.gridUpperPercent = gridUpperPercent;
        this.marketMakerSpreadPercent = marketMakerSpreadPercent;
        this.marketMakerQuantity = marketMakerQuantity;
        this.marketMakerRequoteTicks = marketMakerRequoteTicks;
    }

    /**
     * @return the shared default parameters
     */
    public static StrategyParameters defaults() {
        return DEFAULTS;
    }

    public int getMeanReversionWindow() {
        return meanReversionWindow;
    }

    public double getMeanReversionThresholdPercent() {
        return meanReversionThresholdPercent;
    }

    public int getRsiPeriod() {
        return rsiPeriod;
    }

    public double getRsiOverbought() {
        return rsiOverbought;
    }

    public double getRsiOversold() {
        return rsiOversold;
    }

    public double getGridStepPercent() {
        return gridStepPercent;
    }

    public int getGridQuantity() {
        return gridQuantity;
    }

    public int getGridMaxLevels() {
        return gridMaxLevels;
    }

    /**
     * @return lower grid boundary relative to the first observed price, in
     *         [-100, 0)
     */
    public double getGridLowerPercent() {
        return gridLowerPercent;
    }

    /**
     * @return upper grid boundary relative to the first observed price, in
     *         (0, 100]
     */
    public double getGridUpperPercent() {
        return gridUpperPercent;
    }

    public double getMarketMakerSpreadPercent() {
        return marketMakerSpreadPercent;
    }

    public int getMarketMakerQuantity() {
        return marketMakerQuantity;
    }

    public int getMarketMakerRequoteTicks() {
        return marketMakerRequoteTicks;
    }

    private static void requireThreshold(double value, String what) {
        if (!(value > 0) || value >= 100 || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " threshold must be in (0, 100): " + value);
        }
    }

    private static void requirePercent(double value, String what) {
        if (!(value > 0) || value >= 100 || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be in (0, 100): " + value);
        }
    }

    private static void requireLotQuantity(int value, String what) {
        if (value < TradingRules.BUY_LOT_SIZE
                || value > 100_000
                || value % TradingRules.BUY_LOT_SIZE != 0) {
            throw new IllegalArgumentException(what
                    + " must be a positive 100-share multiple, at most 100000: " + value);
        }
    }

    @Override
    public String toString() {
        return String.format(Locale.US,
                "StrategyParameters[meanWindow=%d, meanThreshold=%.2f%%, "
                        + "rsiPeriod=%d, rsiOverbought=%.1f, rsiOversold=%.1f, "
                        + "gridStep=%.2f%%, gridQty=%d, gridLevels=%d, "
                        + "gridRange=[%.2f%%, %.2f%%], "
                        + "mmSpread=%.2f%%, mmQty=%d, mmRequote=%d]",
                meanReversionWindow, meanReversionThresholdPercent,
                rsiPeriod, rsiOverbought, rsiOversold,
                gridStepPercent, gridQuantity, gridMaxLevels,
                gridLowerPercent, gridUpperPercent,
                marketMakerSpreadPercent, marketMakerQuantity, marketMakerRequoteTicks);
    }
}
