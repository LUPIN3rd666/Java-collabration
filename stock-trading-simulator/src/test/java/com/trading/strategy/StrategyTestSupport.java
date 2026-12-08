package com.trading.strategy;

import com.trading.model.Account;
import com.trading.model.DepthLevel;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.TradingRules;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds small deterministic {@link StrategyContext} fixtures for the strategy
 * unit tests. Only one symbol is needed; the book has a one-cent spread.
 */
final class StrategyTestSupport {

    static final String AGENT = "AI_1";
    static final String SYMBOL = "AAPL";

    private StrategyTestSupport() {
    }

    static Account account(double cash) {
        return new Account(AGENT, cash);
    }

    static StrategyContext context(double lastPrice, List<Double> history,
                                   Account account, int tick) {
        return context(lastPrice, history, account, tick, Set.of());
    }

    static StrategyContext context(double lastPrice, List<Double> history,
                                   Account account, int tick,
                                   Set<String> activeOrderSymbols) {
        double bid = TradingRules.roundToCent(lastPrice - 0.05);
        double ask = TradingRules.roundToCent(lastPrice + 0.05);
        return context(lastPrice, history, account, tick, activeOrderSymbols, bid, ask);
    }

    static StrategyContext context(double lastPrice, List<Double> history,
                                   Account account, int tick,
                                   Set<String> activeOrderSymbols,
                                   double bestBid, double bestAsk) {
        Map<String, Double> prices = Map.of(SYMBOL, lastPrice);
        Map<String, MarketDepth> depths = Map.of(SYMBOL, new MarketDepth(
                SYMBOL, lastPrice,
                List.of(new DepthLevel(bestBid, 10_000, 1)),
                List.of(new DepthLevel(bestAsk, 10_000, 1))));
        Map<String, PriceBand> bands = Map.of(SYMBOL, new PriceBand(SYMBOL, lastPrice, false));
        Map<String, List<Double>> historyMap = Map.of(SYMBOL, List.copyOf(history));

        return new StrategyContext(AGENT, account, prices, depths, bands, historyMap,
                List.of(), activeOrderSymbols, FeeSchedule.ZERO, 2.0,
                LlmSnapshotOptions.FULL, tick);
    }
}
