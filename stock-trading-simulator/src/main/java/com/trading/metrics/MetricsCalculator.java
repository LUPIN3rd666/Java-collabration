package com.trading.metrics;

import com.trading.model.ClosedTrade;
import com.trading.model.Trade;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure, engine-independent performance metrics.
 *
 * <p>The calculator only depends on value objects ({@link EquityPoint},
 * {@link ClosedTrade}, {@link Trade}); it has no reference to the GUI, the
 * matching engine or configuration files. Callers supply the annualization
 * factor and the simulated ticks per day.</p>
 *
 * <p>Definitions:</p>
 * <ul>
 *   <li><strong>Max drawdown</strong>: {@code max(1 - equity_t / peak_t)} over
 *       the per-tick equity curve.</li>
 *   <li><strong>Sharpe ratio</strong>: mean / sample standard deviation of
 *       period returns, multiplied by {@code sqrt(annualizationFactor)}.
 *       When {@code ticksPerDay > 1}, the last equity of each simulated day is
 *       used first (daily aggregation); otherwise every equity point is a
 *       period. A zero standard deviation returns 0.</li>
 *   <li><strong>Win rate</strong>: closed trades with positive realized P&amp;L
 *       divided by all closed trades. A closed trade is one sell fill; its P&amp;L
 *       compares the fill price with the current weighted-average position cost
 *       and is net of both buy-side and sell-side fees. Open positions are not
 *       counted.</li>
 *   <li><strong>Turnover</strong>: traded notional / average equity. The
 *       notional is supplied by the caller and should count each trade once per
 *       agent (even for a self-trade).</li>
 * </ul>
 */
public final class MetricsCalculator {

    private MetricsCalculator() {
    }

    /**
     * Convenience overload: filters closed trades and computes traded notional
     * for one agent.
     */
    public static Metrics calculate(List<EquityPoint> equityPoints,
                                    List<ClosedTrade> closedTrades,
                                    List<Trade> trades,
                                    String agentId,
                                    int annualizationFactor,
                                    int ticksPerDay) {
        List<ClosedTrade> agentClosedTrades = new ArrayList<>();
        if (closedTrades != null) {
            for (ClosedTrade closedTrade : closedTrades) {
                if (agentId == null || agentId.equals(closedTrade.getAgentId())) {
                    agentClosedTrades.add(closedTrade);
                }
            }
        }
        return calculate(equityPoints, agentClosedTrades, tradedNotional(trades, agentId),
                annualizationFactor, ticksPerDay);
    }

    /**
     * @param equityPoints       per-tick equity points, oldest first
     * @param closedTrades       realized sell trades for one agent
     * @param tradedNotional     total buy/sell notional for that agent
     * @param annualizationFactor periods per year, e.g. 252
     * @param ticksPerDay        simulated ticks per day; {@code <= 1} uses every
     *                           tick as a Sharpe period
     */
    public static Metrics calculate(List<EquityPoint> equityPoints,
                                    List<ClosedTrade> closedTrades,
                                    double tradedNotional,
                                    int annualizationFactor,
                                    int ticksPerDay) {
        List<EquityPoint> points = equityPoints == null ? List.of() : equityPoints;
        List<ClosedTrade> closed = closedTrades == null ? List.of() : closedTrades;
        return new Metrics(
                maxDrawdown(points),
                sharpeRatio(points, annualizationFactor, ticksPerDay),
                winRate(closed),
                turnoverRate(points, tradedNotional),
                closedTradeCount(closed));
    }

    /**
     * @return maximum drawdown as a fraction; 0 for an empty curve
     */
    public static double maxDrawdown(List<EquityPoint> equityPoints) {
        if (equityPoints == null || equityPoints.isEmpty()) {
            return 0.0;
        }
        double peak = Double.NaN;
        double maxDrawdown = 0.0;
        for (EquityPoint point : equityPoints) {
            if (Double.isNaN(peak) || point.getEquity() > peak) {
                peak = point.getEquity();
            }
            if (peak > 0) {
                maxDrawdown = Math.max(maxDrawdown, 1.0 - point.getEquity() / peak);
            }
        }
        return maxDrawdown;
    }

    /**
     * @return annualized Sharpe ratio; 0 when there are fewer than two usable
     *         periods, the standard deviation is zero, or the factor is invalid
     */
    public static double sharpeRatio(List<EquityPoint> equityPoints,
                                     int annualizationFactor,
                                     int ticksPerDay) {
        if (annualizationFactor <= 0) {
            return 0.0;
        }
        List<Double> series = periodicEquities(equityPoints, ticksPerDay);
        if (series.size() < 2) {
            return 0.0;
        }

        List<Double> returns = new ArrayList<>();
        for (int i = 1; i < series.size(); i++) {
            double previous = series.get(i - 1);
            if (!(previous > 0)) {
                continue;
            }
            returns.add(series.get(i) / previous - 1.0);
        }
        if (returns.size() < 2) {
            return 0.0;
        }

        double sum = 0.0;
        for (double value : returns) {
            sum += value;
        }
        double mean = sum / returns.size();
        double squared = 0.0;
        for (double value : returns) {
            double diff = value - mean;
            squared += diff * diff;
        }
        double standardDeviation = Math.sqrt(squared / (returns.size() - 1));
        if (!(standardDeviation > 1e-12) || !Double.isFinite(standardDeviation)) {
            return 0.0;
        }
        return mean / standardDeviation * Math.sqrt(annualizationFactor);
    }

    /**
     * Win rate over realized sell fills.
     *
     * <p>Each closed record is one sell fill. The P&amp;L used here compares the
     * sell price with the current weighted-average position cost and is net of
     * both buy-side and sell-side fees; open positions do not count.</p>
     *
     * @return winning closed trades / all closed trades, in [0, 1]
     */
    public static double winRate(List<ClosedTrade> closedTrades) {
        if (closedTrades == null || closedTrades.isEmpty()) {
            return 0.0;
        }
        int winners = 0;
        for (ClosedTrade closedTrade : closedTrades) {
            if (closedTrade.getRealizedPnl() > 0) {
                winners++;
            }
        }
        return (double) winners / closedTrades.size();
    }

    /**
     * @return traded notional / average equity; 0 for an empty curve or a
     *         non-positive average
     */
    public static double turnoverRate(List<EquityPoint> equityPoints, double tradedNotional) {
        if (equityPoints == null || equityPoints.isEmpty()
                || !(tradedNotional > 0) || !Double.isFinite(tradedNotional)) {
            return 0.0;
        }
        double sum = 0.0;
        for (EquityPoint point : equityPoints) {
            sum += point.getEquity();
        }
        double averageEquity = sum / equityPoints.size();
        if (!(averageEquity > 0)) {
            return 0.0;
        }
        return tradedNotional / averageEquity;
    }

    public static int closedTradeCount(List<ClosedTrade> closedTrades) {
        return closedTrades == null ? 0 : closedTrades.size();
    }

    /**
     * Sums the notional of every trade in which the agent participated. A
     * self-trade is counted once, not twice.
     */
    public static double tradedNotional(List<Trade> trades, String agentId) {
        if (trades == null || agentId == null) {
            return 0.0;
        }
        double total = 0.0;
        for (Trade trade : trades) {
            if (agentId.equals(trade.getBuyerId()) || agentId.equals(trade.getSellerId())) {
                total += trade.getNotional();
            }
        }
        return total;
    }

    private static List<Double> periodicEquities(List<EquityPoint> equityPoints,
                                                 int ticksPerDay) {
        if (equityPoints == null || equityPoints.isEmpty()) {
            return List.of();
        }
        List<EquityPoint> sorted = new ArrayList<>(equityPoints);
        sorted.sort(Comparator.comparingInt(EquityPoint::getTick));

        if (ticksPerDay <= 1) {
            List<Double> values = new ArrayList<>(sorted.size());
            for (EquityPoint point : sorted) {
                values.add(point.getEquity());
            }
            return values;
        }

        Map<Integer, EquityPoint> lastOfDay = new TreeMap<>();
        for (EquityPoint point : sorted) {
            int day = (point.getTick() - 1) / ticksPerDay;
            lastOfDay.merge(day, point,
                    (first, second) -> first.getTick() >= second.getTick() ? first : second);
        }
        List<Double> values = new ArrayList<>(lastOfDay.size());
        for (EquityPoint point : lastOfDay.values()) {
            values.add(point.getEquity());
        }
        return values;
    }
}
