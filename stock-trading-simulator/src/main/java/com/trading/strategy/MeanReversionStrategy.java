package com.trading.strategy;

import com.trading.model.TradingRules;

import java.util.List;
import java.util.Locale;

/**
 * Contrarian strategy with two selectable triggers.
 *
 * <h2>Bollinger mode (default in production)</h2>
 * <pre>
 * SMA    = average of the last {@code window} prices
 * STD    = population standard deviation of the same window
 * band   = max(STD * stdMultiplier, tickSize * minBandTicks)
 * BUY    when lastPrice &lt;= SMA - band
 * SELL   when lastPrice &gt;= SMA + band
 * </pre>
 * The standard-deviation band adapts to the current volatility, so a quiet
 * market produces a narrow band and small oscillations become tradeable.
 *
 * <h2>Percent mode (legacy)</h2>
 * <p>When {@code stdMultiplier <= 0} the strategy uses the fixed
 * {@code thresholdPercent} deviation from the SMA. This keeps the old tests and
 * configurations working.</p>
 *
 * <p>When several symbols signal at once, the one with the largest absolute
 * deviation is traded. A signal is ignored when the resulting order would not
 * be actionable (no cash for a 100-share lot, or no sellable shares).</p>
 */
public final class MeanReversionStrategy implements TradingStrategy {

    public static final String NAME = "mean-reversion";

    /** Set {@code -Dstrategy.debug.signals=true} to print signal diagnostics. */
    private static final boolean DEBUG_SIGNALS = Boolean.getBoolean("strategy.debug.signals");

    private final int window;
    private final double thresholdPercent;
    private final double stdMultiplier;
    private final int minBandTicks;
    private int lastDebugTick = -5;

    /**
     * Legacy fixed-percent constructor.
     *
     * @param window           number of prices in the SMA, at least 2
     * @param thresholdPercent deviation from the SMA that triggers a trade
     */
    public MeanReversionStrategy(int window, double thresholdPercent) {
        this(window, thresholdPercent, 0.0, 0);
    }

    /**
     * @param window           number of prices in the SMA, at least 2
     * @param thresholdPercent legacy percent threshold, used when
     *                         {@code stdMultiplier <= 0}
     * @param stdMultiplier    Bollinger band width in standard deviations;
     *                         {@code <= 0} selects percent mode
     * @param minBandTicks     minimum band width in price ticks, so a flat
     *                         window does not produce a zero-width band
     */
    public MeanReversionStrategy(int window, double thresholdPercent,
                                 double stdMultiplier, int minBandTicks) {
        if (window < 2) {
            throw new IllegalArgumentException("SMA window must be >= 2: " + window);
        }
        if (!(thresholdPercent > 0) || thresholdPercent >= 100
                || !Double.isFinite(thresholdPercent)) {
            throw new IllegalArgumentException(
                    "Mean-reversion threshold must be in (0, 100): " + thresholdPercent);
        }
        if (!(stdMultiplier >= 0) || !Double.isFinite(stdMultiplier)) {
            throw new IllegalArgumentException(
                    "Mean-reversion std multiplier must be >= 0: " + stdMultiplier);
        }
        if (minBandTicks < 0) {
            throw new IllegalArgumentException(
                    "Mean-reversion min band ticks must be >= 0: " + minBandTicks);
        }
        this.window = window;
        this.thresholdPercent = thresholdPercent;
        this.stdMultiplier = stdMultiplier;
        this.minBandTicks = minBandTicks;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        Candidate best = null;
        Candidate closest = null;
        int longestHistory = 0;
        boolean signalSeen = false;

        for (String symbol : context.getSymbols()) {
            List<Double> history = context.getPriceHistory().getOrDefault(symbol, List.of());
            longestHistory = Math.max(longestHistory, history.size());
            if (history.size() < window) {
                continue;
            }

            double average = averageLast(history, window);
            if (!(average > 0)) {
                continue;
            }

            double lastPrice = context.getLastPrices().get(symbol);
            double deviationPercent = (lastPrice - average) / average * 100.0;
            double std = standardDeviationLast(history, window, average);
            double band = bandWidth(std, average);
            double upper;
            double lower;
            boolean buy;
            double score;

            if (stdMultiplier > 0) {
                upper = average + band;
                lower = average - band;
                if (lastPrice <= upper && lastPrice >= lower) {
                    Candidate miss = new Candidate(symbol, false, lastPrice, average,
                            deviationPercent, band, upper, lower, std, 0.0, 0, 0.0);
                    if (closest == null
                            || Math.abs(lastPrice - average) > Math.abs(closest.lastPrice
                            - closest.average)) {
                        closest = miss;
                    }
                    continue;
                }
                buy = lastPrice < lower;
                score = std > 0 ? Math.abs(lastPrice - average) / std : 0.0;
            } else {
                upper = average * (1.0 + thresholdPercent / 100.0);
                lower = average * (1.0 - thresholdPercent / 100.0);
                if (Math.abs(deviationPercent) < thresholdPercent) {
                    Candidate miss = new Candidate(symbol, false, lastPrice, average,
                            deviationPercent, thresholdPercent, upper, lower, 0.0, 0.0, 0, 0.0);
                    if (closest == null
                            || Math.abs(deviationPercent) > Math.abs(closest.deviationPercent)) {
                        closest = miss;
                    }
                    continue;
                }
                buy = deviationPercent < 0;
                score = Math.abs(deviationPercent);
            }
            signalSeen = true;

            double price = buy
                    ? StrategySupport.buyPrice(context, symbol)
                    : StrategySupport.sellPrice(context, symbol);
            int quantity = buy
                    ? StrategySupport.buyQuantity(context, price)
                    : StrategySupport.sellQuantity(context, symbol);

            if (buy && quantity < TradingRules.BUY_LOT_SIZE) {
                continue;
            }
            if (!buy && quantity < 1) {
                continue;
            }

            Candidate candidate = new Candidate(symbol, buy, lastPrice, average,
                    deviationPercent, band, upper, lower, std, price, quantity, score);
            if (best == null || score > best.score) {
                best = candidate;
            }
        }

        if (DEBUG_SIGNALS && context.getTick() - lastDebugTick >= 5) {
            lastDebugTick = context.getTick();
            Candidate shown = best != null ? best : closest;
            if (shown != null) {
                System.out.printf(Locale.US,
                        "[MEANREV] t=%d %s last=%.2f sma=%.2f std=%.3f band=%.3f "
                                + "range=[%.2f,%.2f] dev=%+.3f%% z=%.2f -> %s%n",
                        context.getTick(), shown.symbol, shown.lastPrice, shown.average,
                        shown.std, shown.band, shown.lower, shown.upper,
                        shown.deviationPercent, shown.score,
                        best == null ? "HOLD" : (best.buy ? "BUY" : "SELL"));
            }
        }

        if (best == null) {
            if (longestHistory < window) {
                return OrderIntent.hold(String.format(Locale.US,
                        "mean-reversion: warming up (need %d prices, have %d)",
                        window, longestHistory));
            }
            if (signalSeen) {
                return OrderIntent.hold(
                        "mean-reversion: signal found but not actionable (cash/shares)");
            }
            if (closest != null) {
                double gap = Math.abs(closest.lastPrice - closest.average) - closest.band;
                return OrderIntent.hold(String.format(Locale.US,
                        "mean-reversion: closest %s last %.2f sma %.2f band %.3f "
                                + "range [%.2f, %.2f] gap %.3f (need %.3f)",
                        closest.symbol, closest.lastPrice, closest.average, closest.band,
                        closest.lower, closest.upper, Math.max(0.0, gap), closest.band));
            }
            return OrderIntent.hold(String.format(Locale.US,
                    "mean-reversion: no symbol beyond threshold (window %d)", window));
        }

        String rationale = stdMultiplier > 0
                ? String.format(Locale.US,
                "mean-reversion %s last %.2f vs SMA%d %.2f (z %.2f, band %.3f)",
                best.symbol, best.lastPrice, window, best.average, best.score, best.band)
                : String.format(Locale.US,
                "mean-reversion %s last %.2f vs SMA%d %.2f (%+.2f%%)",
                best.symbol, best.lastPrice, window, best.average, best.deviationPercent);

        return best.buy
                ? OrderIntent.buy(best.symbol, best.price, best.quantity, rationale)
                : OrderIntent.sell(best.symbol, best.price, best.quantity, rationale);
    }

    private double bandWidth(double std, double average) {
        if (stdMultiplier <= 0) {
            return average * thresholdPercent / 100.0;
        }
        return Math.max(std * stdMultiplier, TradingRules.TICK_SIZE * minBandTicks);
    }

    /**
     * @return arithmetic mean of the last {@code window} prices
     */
    static double averageLast(List<Double> prices, int window) {
        if (window < 1 || prices.size() < window) {
            throw new IllegalArgumentException("Not enough prices for window " + window);
        }
        double sum = 0.0;
        int start = prices.size() - window;
        for (int i = start; i < prices.size(); i++) {
            sum += prices.get(i);
        }
        return sum / window;
    }

    /**
     * @return population standard deviation of the last {@code window} prices
     */
    static double standardDeviationLast(List<Double> prices, int window, double average) {
        if (window < 2 || prices.size() < window) {
            return 0.0;
        }
        double sum = 0.0;
        int start = prices.size() - window;
        for (int i = start; i < prices.size(); i++) {
            double difference = prices.get(i) - average;
            sum += difference * difference;
        }
        return Math.sqrt(sum / window);
    }

    /**
     * One actionable candidate chosen among several symbols.
     */
    private static final class Candidate {
        private final String symbol;
        private final boolean buy;
        private final double lastPrice;
        private final double average;
        private final double deviationPercent;
        private final double band;
        private final double upper;
        private final double lower;
        private final double std;
        private final double price;
        private final int quantity;
        private final double score;

        private Candidate(String symbol, boolean buy, double lastPrice, double average,
                          double deviationPercent, double band, double upper, double lower,
                          double std, double price, int quantity, double score) {
            this.symbol = symbol;
            this.buy = buy;
            this.lastPrice = lastPrice;
            this.average = average;
            this.deviationPercent = deviationPercent;
            this.band = band;
            this.upper = upper;
            this.lower = lower;
            this.std = std;
            this.price = price;
            this.quantity = quantity;
            this.score = score;
        }
    }
}
