package com.trading.strategy;

import com.trading.model.TradingRules;

import java.util.List;
import java.util.Locale;

/**
 * Relative Strength Index strategy with a fixed look-back period.
 *
 * <p>This implementation uses the fixed-window "Cutler" RSI: average gain and
 * average loss are computed over the last {@code period} price changes, so the
 * result depends only on the bounded history supplied by
 * {@link StrategyContext}. That keeps the strategy deterministic and avoids an
 * unbounded smoothing state.</p>
 *
 * <pre>
 * RSI = 100 - 100 / (1 + averageGain / averageLoss)
 *
 * RSI &ge; overbought -&gt; SELL
 * RSI &le; oversold   -&gt; BUY
 * otherwise           -&gt; HOLD
 * </pre>
 *
 * <p>Edge cases: no losses means RSI = 100; no gains means RSI = 0; a perfectly
 * flat window returns 50 (neutral). The strategy needs {@code period + 1}
 * prices, i.e. {@code period} changes.</p>
 */
public final class RsiStrategy implements TradingStrategy {

    public static final String NAME = "rsi";

    private static final double EPSILON = 1e-12;

    private final int period;
    private final double overbought;
    private final double oversold;

    /**
     * @param period     number of price changes, at least 2
     * @param overbought overbought threshold in (0, 100)
     * @param oversold   oversold threshold in (0, 100), lower than overbought
     */
    public RsiStrategy(int period, double overbought, double oversold) {
        if (period < 2) {
            throw new IllegalArgumentException("RSI period must be >= 2: " + period);
        }
        requireThreshold(overbought, "overbought");
        requireThreshold(oversold, "oversold");
        if (oversold >= overbought) {
            throw new IllegalArgumentException(
                    "RSI oversold must be lower than overbought: "
                            + oversold + " >= " + overbought);
        }
        this.period = period;
        this.overbought = overbought;
        this.oversold = oversold;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        Candidate best = null;
        int longestHistory = 0;
        boolean signalSeen = false;

        for (String symbol : context.getSymbols()) {
            List<Double> history = context.getPriceHistory().getOrDefault(symbol, List.of());
            longestHistory = Math.max(longestHistory, history.size());
            if (history.size() < period + 1) {
                continue;
            }

            double rsi = calculateRsi(history, period);
            boolean overboughtSignal = rsi >= overbought;
            boolean oversoldSignal = rsi <= oversold;
            if (!overboughtSignal && !oversoldSignal) {
                continue;
            }
            signalSeen = true;

            boolean buy = oversoldSignal;
            double score = overboughtSignal
                    ? rsi - overbought
                    : oversold - rsi;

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

            if (best == null || score > best.score) {
                best = new Candidate(symbol, buy, rsi, price, quantity, score);
            }
        }

        if (best == null) {
            if (longestHistory < period + 1) {
                return OrderIntent.hold(String.format(Locale.US,
                        "RSI: warming up (need %d prices, have %d)",
                        period + 1, longestHistory));
            }
            if (signalSeen) {
                return OrderIntent.hold("RSI: signal found but not actionable (cash/shares)");
            }
            return OrderIntent.hold(String.format(Locale.US,
                    "RSI%d: no symbol at overbought %.1f or oversold %.1f",
                    period, overbought, oversold));
        }

        String rationale = best.buy
                ? String.format(Locale.US, "RSI%d %.1f <= %.1f oversold",
                        period, best.rsi, oversold)
                : String.format(Locale.US, "RSI%d %.1f >= %.1f overbought",
                        period, best.rsi, overbought);

        return best.buy
                ? OrderIntent.buy(best.symbol, best.price, best.quantity, rationale)
                : OrderIntent.sell(best.symbol, best.price, best.quantity, rationale);
    }

    /**
     * Fixed-window RSI over the last {@code period} changes.
     *
     * @param prices oldest first, at least {@code period + 1} values
     * @param period number of changes
     */
    static double calculateRsi(List<Double> prices, int period) {
        if (period < 1 || prices.size() < period + 1) {
            throw new IllegalArgumentException(
                    "RSI needs at least " + (period + 1) + " prices");
        }

        int start = prices.size() - period;
        double gains = 0.0;
        double losses = 0.0;
        for (int i = start; i < prices.size(); i++) {
            double change = prices.get(i) - prices.get(i - 1);
            if (change > 0) {
                gains += change;
            } else {
                losses -= change;
            }
        }

        if (losses < EPSILON) {
            return gains > EPSILON ? 100.0 : 50.0;
        }
        double relativeStrength = gains / losses;
        return 100.0 - 100.0 / (1.0 + relativeStrength);
    }

    private static void requireThreshold(double value, String what) {
        if (!(value > 0) || value >= 100 || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " threshold must be in (0, 100): " + value);
        }
    }

    private static final class Candidate {
        private final String symbol;
        private final boolean buy;
        private final double rsi;
        private final double price;
        private final int quantity;
        private final double score;

        private Candidate(String symbol, boolean buy, double rsi,
                          double price, int quantity, double score) {
            this.symbol = symbol;
            this.buy = buy;
            this.rsi = rsi;
            this.price = price;
            this.quantity = quantity;
            this.score = score;
        }
    }
}
