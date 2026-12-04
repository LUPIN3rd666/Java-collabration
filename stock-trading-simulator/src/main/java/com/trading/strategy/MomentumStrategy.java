package com.trading.strategy;

import com.trading.model.Account;
import com.trading.model.MarketDepth;
import com.trading.model.TradingRules;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Simple moving-average crossover strategy.
 *
 * <p>When the short average rises above the long average the agent buys; when it
 * falls below, the agent sells. The strategy waits for enough history, ignores
 * deviations inside the configured thresholds and never quotes outside the daily
 * price band.</p>
 *
 * <p>Buy orders are sized in whole 100-share lots, capped by
 * {@code max.buy.lots} and by {@code position.fraction} of the buying power.
 * Sell orders may use odd lots and are capped by {@code max.sell.quantity}.</p>
 *
 * <p>All parameters are injected at construction; the strategy never reads a
 * properties file or any global configuration.</p>
 */
public final class MomentumStrategy implements TradingStrategy {

    public static final String NAME = "momentum";

    private final int shortWindow;
    private final int longWindow;
    private final double buyThreshold;
    private final double sellThreshold;
    private final double positionFraction;
    private final int maxBuyLots;
    private final int maxSellQuantity;

    /**
     * Compatibility constructor using {@link StrategyDefaults}.
     */
    public MomentumStrategy() {
        this(StrategyDefaults.MA_SHORT, StrategyDefaults.MA_LONG,
                StrategyDefaults.BUY_THRESHOLD, StrategyDefaults.SELL_THRESHOLD,
                StrategyDefaults.POSITION_FRACTION, StrategyDefaults.MAX_BUY_LOTS,
                StrategyDefaults.MAX_SELL_QUANTITY);
    }

    public MomentumStrategy(int shortWindow, int longWindow,
                            double buyThreshold, double sellThreshold,
                            double positionFraction, int maxBuyLots, int maxSellQuantity) {
        if (shortWindow < 1 || shortWindow > StrategyDefaults.MAX_WINDOW) {
            throw new IllegalArgumentException("ma.short must be in [1, "
                    + StrategyDefaults.MAX_WINDOW + "]: " + shortWindow);
        }
        if (longWindow <= shortWindow || longWindow > StrategyDefaults.MAX_WINDOW) {
            throw new IllegalArgumentException("ma.long must satisfy "
                    + shortWindow + " < ma.long <= " + StrategyDefaults.MAX_WINDOW
                    + ": " + longWindow);
        }
        if (!(buyThreshold > 0) || buyThreshold > StrategyDefaults.MAX_THRESHOLD_PERCENT) {
            throw new IllegalArgumentException("buy.threshold must be in (0, "
                    + StrategyDefaults.MAX_THRESHOLD_PERCENT + "]: " + buyThreshold);
        }
        if (!(sellThreshold < 0) || sellThreshold < -StrategyDefaults.MAX_THRESHOLD_PERCENT) {
            throw new IllegalArgumentException("sell.threshold must be in [-"
                    + StrategyDefaults.MAX_THRESHOLD_PERCENT + ", 0): " + sellThreshold);
        }
        if (!(positionFraction > 0) || positionFraction > 1.0) {
            throw new IllegalArgumentException("position.fraction must be in (0, 1]: "
                    + positionFraction);
        }
        if (maxBuyLots < 1 || maxBuyLots > StrategyDefaults.MAX_LOTS) {
            throw new IllegalArgumentException("max.buy.lots must be in [1, "
                    + StrategyDefaults.MAX_LOTS + "]: " + maxBuyLots);
        }
        if (maxSellQuantity < 1 || maxSellQuantity > StrategyDefaults.MAX_SELL_QUANTITY_LIMIT) {
            throw new IllegalArgumentException("max.sell.quantity must be in [1, "
                    + StrategyDefaults.MAX_SELL_QUANTITY_LIMIT + "]: " + maxSellQuantity);
        }

        this.shortWindow = shortWindow;
        this.longWindow = longWindow;
        this.buyThreshold = buyThreshold;
        this.sellThreshold = sellThreshold;
        this.positionFraction = positionFraction;
        this.maxBuyLots = maxBuyLots;
        this.maxSellQuantity = maxSellQuantity;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        String symbol = null;
        double bestDeviation = 0.0;
        double fastAverage = 0.0;
        double slowAverage = 0.0;

        for (Map.Entry<String, List<Double>> entry : context.getPriceHistory().entrySet()) {
            List<Double> history = entry.getValue();
            if (history.size() < longWindow) {
                continue;
            }
            double fast = averageOfLast(history, shortWindow);
            double slow = averageOfLast(history, longWindow);
            if (slow <= 0) {
                continue;
            }
            double deviation = (fast - slow) / slow * 100.0;
            if (Math.abs(deviation) > Math.abs(bestDeviation)) {
                bestDeviation = deviation;
                symbol = entry.getKey();
                fastAverage = fast;
                slowAverage = slow;
            }
        }

        if (symbol == null) {
            return OrderIntent.hold("warming up: not enough price history");
        }

        boolean buy = bestDeviation >= buyThreshold;
        boolean sell = bestDeviation <= sellThreshold;
        if (!buy && !sell) {
            return OrderIntent.hold("no clear trend on " + symbol);
        }

        double lastPrice = context.getLastPrices().get(symbol);
        MarketDepth depth = context.getDepth(symbol);
        double price;
        if (buy) {
            price = depth.hasBestAsk()
                    ? Math.min(depth.getBestAsk(), context.getMaxBuyPrice(symbol))
                    : Math.min(lastPrice * 1.001, context.getMaxBuyPrice(symbol));
        } else {
            price = depth.hasBestBid()
                    ? Math.max(depth.getBestBid(), context.getMinSellPrice(symbol))
                    : Math.max(lastPrice * 0.999, context.getMinSellPrice(symbol));
        }
        price = TradingRules.roundToCent(context.clampToBand(symbol, price));

        Account account = context.getAccount();
        String rationale = String.format(Locale.US,
                "SMA%d=%.2f %s SMA%d=%.2f (%+.2f%%)",
                shortWindow, fastAverage, buy ? ">" : "<",
                longWindow, slowAverage, bestDeviation);

        if (buy) {
            int affordableLots = context.maxAffordableBuyLots(price);
            int lotsByFraction = (int) Math.floor(affordableLots * positionFraction);
            int lots = Math.min(lotsByFraction, maxBuyLots);
            if (lots < 1) {
                return OrderIntent.hold("not enough cash for one 100-share lot");
            }
            return OrderIntent.buy(symbol, price,
                    lots * TradingRules.BUY_LOT_SIZE, rationale);
        }

        int quantity = Math.min(account.getAvailableShares(symbol), maxSellQuantity);
        if (quantity < 1) {
            return OrderIntent.hold("no sellable shares on the momentum signal");
        }
        return OrderIntent.sell(symbol, price, quantity, rationale);
    }

    private static double averageOfLast(List<Double> history, int window) {
        double sum = 0.0;
        int start = history.size() - window;
        for (int i = start; i < history.size(); i++) {
            sum += history.get(i);
        }
        return sum / window;
    }
}
