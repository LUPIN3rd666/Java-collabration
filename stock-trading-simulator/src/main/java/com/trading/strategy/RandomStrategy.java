package com.trading.strategy;

import com.trading.model.Account;
import com.trading.model.MarketDepth;
import com.trading.model.TradingRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Baseline strategy: pick a random symbol and side, size the order so that it
 * stays affordable, and quote at the touch of the book when one exists.
 *
 * <p>Buy orders are emitted in whole 100-share lots, as A-share rules require.
 * Sell orders may use odd lots when the position is smaller than one lot.</p>
 *
 * <p>It is intentionally simple and fully deterministic for a given seed, which
 * makes it useful as a control group when comparing human and AI performance.
 * Sizing and off-book deviation are injected at construction rather than
 * hard-coded.</p>
 */
public final class RandomStrategy implements TradingStrategy {

    public static final String NAME = "random";

    private final Random random;
    private final long seed;
    private final int maxBuyLots;
    private final int maxSellLots;
    private final double noBookDeviation;

    /**
     * Compatibility constructor using {@link StrategyDefaults}.
     */
    public RandomStrategy(long seed, double priceBoundPercent) {
        this(seed, priceBoundPercent,
                StrategyDefaults.RANDOM_MAX_BUY_LOTS,
                StrategyDefaults.RANDOM_MAX_SELL_LOTS,
                StrategyDefaults.RANDOM_NO_BOOK_DEVIATION);
    }

    public RandomStrategy(long seed, double priceBoundPercent,
                          int maxBuyLots, int maxSellLots, double noBookDeviation) {
        if (maxBuyLots < 1 || maxBuyLots > StrategyDefaults.MAX_LOTS) {
            throw new IllegalArgumentException("random.max.buy.lots must be in [1, "
                    + StrategyDefaults.MAX_LOTS + "]: " + maxBuyLots);
        }
        if (maxSellLots < 1 || maxSellLots > StrategyDefaults.MAX_LOTS) {
            throw new IllegalArgumentException("random.max.sell.lots must be in [1, "
                    + StrategyDefaults.MAX_LOTS + "]: " + maxSellLots);
        }
        if (!(noBookDeviation > 0)
                || noBookDeviation > StrategyDefaults.MAX_NO_BOOK_DEVIATION) {
            throw new IllegalArgumentException("random.no.book.deviation must be in (0, "
                    + StrategyDefaults.MAX_NO_BOOK_DEVIATION + "]: " + noBookDeviation);
        }
        this.random = new Random(seed);
        this.seed = seed;
        this.maxBuyLots = maxBuyLots;
        this.maxSellLots = maxSellLots;
        this.noBookDeviation = noBookDeviation;
    }

    @Override
    public synchronized void resetRuntimeState() {
        random.setSeed(seed);
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        List<String> symbols = context.getSymbols();
        if (symbols.isEmpty()) {
            return OrderIntent.hold("no symbols");
        }

        Account account = context.getAccount();
        boolean buy = random.nextBoolean();
        String symbol = chooseSymbol(context, symbols, account, buy);
        if (symbol == null) {
            return OrderIntent.hold(buy
                    ? "not enough cash for one 100-share lot"
                    : "no sellable position");
        }

        double lastPrice = context.getLastPrices().get(symbol);
        MarketDepth depth = context.getDepth(symbol);

        double price;
        if (buy) {
            double bestAsk = depth.hasBestAsk() ? depth.getBestAsk() : Double.NaN;
            price = depth.hasBestAsk()
                    ? Math.min(bestAsk, context.getMaxBuyPrice(symbol))
                    : lastPrice * (1.0 + noBookDeviation);
        } else {
            double bestBid = depth.hasBestBid() ? depth.getBestBid() : Double.NaN;
            price = depth.hasBestBid()
                    ? Math.max(bestBid, context.getMinSellPrice(symbol))
                    : lastPrice * (1.0 - noBookDeviation);
        }
        price = TradingRules.roundToCent(context.clampToBand(symbol, price));
        if (price < 0.01) {
            price = 0.01;
        }

        if (buy) {
            int lots = Math.min(context.maxAffordableBuyLots(price), maxBuyLots);
            if (lots < 1) {
                return OrderIntent.hold("not enough cash for one 100-share lot");
            }
            int quantity = lots * TradingRules.BUY_LOT_SIZE;
            return OrderIntent.buy(symbol, price, quantity,
                    "random bullish quote on " + symbol);
        }

        int owned = account.getAvailableShares(symbol);
        if (owned <= 0) {
            return OrderIntent.hold("no shares of " + symbol);
        }
        int quantity = Math.min(owned,
                TradingRules.BUY_LOT_SIZE * (1 + random.nextInt(maxSellLots)));
        return OrderIntent.sell(symbol, price, quantity,
                "random bearish quote on " + symbol);
    }

    /**
     * Picks a symbol the agent can actually trade: a buy needs one affordable
     * lot, a sell needs sellable shares (T+1 shares do not count).
     */
    private String chooseSymbol(StrategyContext context, List<String> symbols,
                                Account account, boolean buy) {
        List<String> candidates = new ArrayList<>();
        for (String symbol : symbols) {
            if (buy) {
                double lastPrice = context.getLastPrices().get(symbol);
                int affordable = Math.min(context.maxAffordableBuyLots(lastPrice), maxBuyLots);
                if (affordable >= 1) {
                    candidates.add(symbol);
                }
            } else if (account.getAvailableShares(symbol) > 0) {
                candidates.add(symbol);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    static double roundToCent(double value) {
        return TradingRules.roundToCent(value);
    }
}
