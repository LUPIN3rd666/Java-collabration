package com.trading.strategy;

import com.trading.model.TradingRules;

import java.util.List;
import java.util.Locale;

/**
 * Contrarian strategy based on a fixed-window simple moving average.
 *
 * <p>For every symbol with at least {@code window} recorded prices:</p>
 *
 * <pre>
 * SMA       = average of the last {@code window} prices
 * deviation = (lastPrice - SMA) / SMA × 100
 *
 * deviation &le; -threshold  -&gt; BUY   (price is below the mean)
 * deviation &ge; +threshold  -&gt; SELL  (price is above the mean)
 * otherwise                   -&gt; HOLD
 * </pre>
 *
 * <p>The strategy reads the bounded history supplied by
 * {@link StrategyContext}; it never keeps an unbounded price buffer of its own.
 * The runner sizes that history from the configured window, so the memory used
 * by this strategy is fixed for a run.</p>
 *
 * <p>When several symbols signal at once, the one with the largest absolute
 * deviation is traded. A signal is ignored when the resulting order would not
 * be actionable (no cash for a 100-share lot, or no sellable shares).</p>
 */
public final class MeanReversionStrategy implements TradingStrategy {

    public static final String NAME = "mean-reversion";

    private final int window;
    private final double thresholdPercent;

    /**
     * @param window           number of prices in the SMA, at least 2
     * @param thresholdPercent deviation from the SMA that triggers a trade
     */
    public MeanReversionStrategy(int window, double thresholdPercent) {
        if (window < 2) {
            throw new IllegalArgumentException("SMA window must be >= 2: " + window);
        }
        if (!(thresholdPercent > 0) || thresholdPercent >= 100
                || !Double.isFinite(thresholdPercent)) {
            throw new IllegalArgumentException(
                    "Mean-reversion threshold must be in (0, 100): " + thresholdPercent);
        }
        this.window = window;
        this.thresholdPercent = thresholdPercent;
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
            if (history.size() < window) {
                continue;
            }

            double average = averageLast(history, window);
            if (!(average > 0)) {
                continue;
            }

            double lastPrice = context.getLastPrices().get(symbol);
            double deviationPercent = (lastPrice - average) / average * 100.0;
            if (Math.abs(deviationPercent) < thresholdPercent) {
                continue;
            }
            signalSeen = true;

            boolean buy = deviationPercent < 0;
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

            double score = Math.abs(deviationPercent);
            if (best == null || score > best.score) {
                best = new Candidate(symbol, buy, lastPrice, average,
                        deviationPercent, price, quantity, score);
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
            return OrderIntent.hold(String.format(Locale.US,
                    "mean-reversion: no symbol beyond +/-%.2f%% of SMA%d",
                    thresholdPercent, window));
        }

        String rationale = String.format(Locale.US,
                "mean-reversion %s last %.2f vs SMA%d %.2f (%+.2f%%)",
                best.symbol, best.lastPrice, window, best.average, best.deviationPercent);

        return best.buy
                ? OrderIntent.buy(best.symbol, best.price, best.quantity, rationale)
                : OrderIntent.sell(best.symbol, best.price, best.quantity, rationale);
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
     * One actionable candidate chosen among several symbols.
     */
    private static final class Candidate {
        private final String symbol;
        private final boolean buy;
        private final double lastPrice;
        private final double average;
        private final double deviationPercent;
        private final double price;
        private final int quantity;
        private final double score;

        private Candidate(String symbol, boolean buy, double lastPrice, double average,
                          double deviationPercent, double price, int quantity, double score) {
            this.symbol = symbol;
            this.buy = buy;
            this.lastPrice = lastPrice;
            this.average = average;
            this.deviationPercent = deviationPercent;
            this.price = price;
            this.quantity = quantity;
            this.score = score;
        }
    }
}
