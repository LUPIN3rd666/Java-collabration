package com.trading.strategy;

import com.trading.model.MarketDepth;
import com.trading.model.TradingRules;

/**
 * Small quoting helpers shared by the mean-reversion and RSI strategies.
 *
 * <p>Keeping the sizing and price rules in one place avoids two independent
 * copies drifting apart. The existing random and momentum strategies keep
 * their own copies because they are intentionally left unchanged.</p>
 */
final class StrategySupport {

    static final int MAX_BUY_LOTS = 3;
    static final int MAX_SELL_QUANTITY = 300;

    private StrategySupport() {
    }

    /**
     * @return a limit price just at/inside the ask, clipped to the strategy
     *         bound and the daily band
     */
    static double buyPrice(StrategyContext context, String symbol) {
        MarketDepth depth = context.getDepth(symbol);
        double lastPrice = context.getLastPrices().get(symbol);
        double raw = depth.hasBestAsk()
                ? Math.min(depth.getBestAsk(), context.getMaxBuyPrice(symbol))
                : lastPrice * 1.001;
        return normalize(context, symbol, raw);
    }

    /**
     * @return a limit price just at/inside the bid, clipped to the strategy
     *         bound and the daily band
     */
    static double sellPrice(StrategyContext context, String symbol) {
        MarketDepth depth = context.getDepth(symbol);
        double lastPrice = context.getLastPrices().get(symbol);
        double raw = depth.hasBestBid()
                ? Math.max(depth.getBestBid(), context.getMinSellPrice(symbol))
                : lastPrice * 0.999;
        return normalize(context, symbol, raw);
    }

    /**
     * @return a 100-share-lot buy quantity, or {@code 0} when one lot is not
     *         affordable
     */
    static int buyQuantity(StrategyContext context, double price) {
        int lots = Math.min(context.maxAffordableBuyLots(price), MAX_BUY_LOTS);
        return lots < 1 ? 0 : lots * TradingRules.BUY_LOT_SIZE;
    }

    /**
     * @return a sellable quantity (odd lots allowed), or {@code 0}
     */
    static int sellQuantity(StrategyContext context, String symbol) {
        return Math.min(context.getAccount().getAvailableShares(symbol),
                MAX_SELL_QUANTITY);
    }

    private static double normalize(StrategyContext context, String symbol, double raw) {
        double price = TradingRules.roundToCent(context.clampToBand(symbol, raw));
        return Math.max(0.01, price);
    }
}
