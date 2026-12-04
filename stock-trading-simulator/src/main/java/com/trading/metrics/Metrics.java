package com.trading.metrics;

import java.util.Locale;

/**
 * Metrics computed from an equity curve and realized closed trades.
 */
public final class Metrics {

    private final double maxDrawdown;
    private final double sharpeRatio;
    private final double winRate;
    private final double turnoverRate;
    private final int closedTradeCount;

    public Metrics(double maxDrawdown, double sharpeRatio, double winRate,
                   double turnoverRate, int closedTradeCount) {
        this.maxDrawdown = maxDrawdown;
        this.sharpeRatio = sharpeRatio;
        this.winRate = winRate;
        this.turnoverRate = turnoverRate;
        this.closedTradeCount = closedTradeCount;
    }

    /**
     * @return maximum drawdown as a fraction, e.g. {@code 0.25} for 25%
     */
    public double getMaxDrawdown() {
        return maxDrawdown;
    }

    /**
     * @return annualized Sharpe ratio; {@code 0} when the return standard
     *         deviation is zero or there are not enough periods
     */
    public double getSharpeRatio() {
        return sharpeRatio;
    }

    /**
     * @return winning closed trades / all closed trades, in [0, 1]
     */
    public double getWinRate() {
        return winRate;
    }

    /**
     * @return traded notional / average equity
     */
    public double getTurnoverRate() {
        return turnoverRate;
    }

    public int getClosedTradeCount() {
        return closedTradeCount;
    }

    @Override
    public String toString() {
        return String.format(Locale.US,
                "Metrics[mdd=%.4f, sharpe=%.4f, win=%.4f, turnover=%.4f, closed=%d]",
                maxDrawdown, sharpeRatio, winRate, turnoverRate, closedTradeCount);
    }
}
