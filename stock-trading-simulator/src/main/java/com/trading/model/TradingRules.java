package com.trading.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Market-wide A-share trading rules.
 *
 * <p>Keeping the constants in one place makes the rules easy to find and lets
 * the engine, the strategies and the tests agree on them.</p>
 */
public final class TradingRules {

    /** A buy order must be a whole multiple of this lot size. */
    public static final int BUY_LOT_SIZE = 100;

    /** Minimum price increment (one cent) for A-share prices. */
    public static final double TICK_SIZE = 0.01;

    /** Daily price limit of an ordinary stock, in percent. */
    public static final double NORMAL_PRICE_LIMIT_PERCENT = 10.0;

    /** Daily price limit of a special-treatment (ST) stock, in percent. */
    public static final double ST_PRICE_LIMIT_PERCENT = 5.0;

    private TradingRules() {
    }

    /**
     * @return the daily limit in percent for the given stock kind
     */
    public static double priceLimitPercent(boolean st) {
        return st ? ST_PRICE_LIMIT_PERCENT : NORMAL_PRICE_LIMIT_PERCENT;
    }

    /**
     * Rounds a price to the A-share tick of one cent.
     *
     * <p>Rounding rule: <strong>HALF_UP</strong> (四舍五入，半向上), i.e. a
     * third decimal of 5 or more rounds away from zero. The calculation uses
     * {@link BigDecimal} so the rule is applied to the decimal value of the
     * argument rather than to its binary floating-point expansion.</p>
     *
     * <p>Every price-limit calculation must go through this method so that the
     * upper and lower limits of a stock always use exactly the same rounding
     * rule. Other price calculations (strategies, order entry) should use it as
     * well when they need to stay on a one-cent tick.</p>
     *
     * @param val price to round; normally positive
     * @return the price rounded to two decimals with HALF_UP
     */
    public static double roundToCent(double val) {
        return BigDecimal.valueOf(val)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * @return the upper limit price of the trading day
     */
    public static double limitUp(double preClose, boolean st) {
        return roundToCent(preClose * (1.0 + priceLimitPercent(st) / 100.0));
    }

    /**
     * @return the lower limit price of the trading day
     */
    public static double limitDown(double preClose, boolean st) {
        return roundToCent(preClose * (1.0 - priceLimitPercent(st) / 100.0));
    }
}
