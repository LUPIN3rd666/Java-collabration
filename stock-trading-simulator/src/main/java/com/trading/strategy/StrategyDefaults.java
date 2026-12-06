package com.trading.strategy;

/**
 * Central defaults and accepted ranges for the configurable strategies.
 *
 * <p>Values are chosen to preserve the behaviour that existed before the
 * parameters were externalised: a 3/8 SMA crossover, a 0.005% signal threshold,
 * three buy lots and a 300-share sell cap. New configuration files can override
 * them through {@code strategy.*} and per-agent
 * {@code agent.<id>.strategy.*} keys.</p>
 */
public final class StrategyDefaults {

    public static final String KEY_MA_SHORT = "ma.short";
    public static final String KEY_MA_LONG = "ma.long";
    public static final String KEY_BUY_THRESHOLD = "buy.threshold";
    public static final String KEY_SELL_THRESHOLD = "sell.threshold";
    public static final String KEY_POSITION_FRACTION = "position.fraction";
    public static final String KEY_MAX_BUY_LOTS = "max.buy.lots";
    public static final String KEY_MAX_SELL_QUANTITY = "max.sell.quantity";

    public static final String KEY_RANDOM_MAX_BUY_LOTS = "random.max.buy.lots";
    public static final String KEY_RANDOM_MAX_SELL_LOTS = "random.max.sell.lots";
    public static final String KEY_RANDOM_NO_BOOK_DEVIATION = "random.no.book.deviation";

    public static final int MA_SHORT = 3;
    public static final int MA_LONG = 8;
    public static final double BUY_THRESHOLD = 0.005;
    public static final double SELL_THRESHOLD = -0.005;
    public static final double POSITION_FRACTION = 1.0;
    public static final int MAX_BUY_LOTS = 3;
    public static final int MAX_SELL_QUANTITY = 300;

    public static final int RANDOM_MAX_BUY_LOTS = 3;
    public static final int RANDOM_MAX_SELL_LOTS = 3;
    public static final double RANDOM_NO_BOOK_DEVIATION = 0.001;

    /** Hard cap for the SMA windows, matching the bounded price history. */
    public static final int MAX_WINDOW = 1000;

    /** Signals are expressed in percent, so 100 is already extreme. */
    public static final double MAX_THRESHOLD_PERCENT = 100.0;

    public static final int MAX_LOTS = 1000;
    public static final int MAX_SELL_QUANTITY_LIMIT = 1_000_000;
    public static final double MAX_NO_BOOK_DEVIATION = 1.0;

    private StrategyDefaults() {
    }
}
