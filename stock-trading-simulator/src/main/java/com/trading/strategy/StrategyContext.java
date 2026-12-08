package com.trading.strategy;

import com.trading.model.Account;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.model.TradingRules;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable view of the public market handed to every strategy.
 *
 * <p>All agents (random, momentum and future LLM strategies) receive the same
 * information set: the full list of symbols, each symbol's last price, daily
 * band, best quotes and a short recent-price series. No agent receives a
 * privileged subset and no agent receives another agent's private account
 * data.</p>
 *
 * <p>Token efficiency is kept by limiting the amount of history and depth:
 * the runner caps recent prices and exposes a bounded book snapshot. The
 * {@link #toLlmSnapshot()} projection goes one step further and drops the
 * multi-level book entirely, keeping only best bid/ask and recent prices per
 * symbol. It still covers every symbol, so an LLM can choose any stock.</p>
 */
public final class StrategyContext {

    /** Maximum number of recent prices copied into the LLM snapshot. */
    private static final int LLM_RECENT_PRICES = 5;

    private final String agentId;
    private final Account account;
    private final Map<String, Double> lastPrices;
    private final Map<String, MarketDepth> depths;
    private final Map<String, PriceBand> priceBands;
    private final Map<String, List<Double>> priceHistory;
    private final List<Long> activeOrderIds;
    private final Set<String> activeOrderSymbols;
    private final List<ActiveOrderView> activeOrders;
    private final List<Trade> recentTrades;
    private final Map<String, Long> tickVolumes;
    private final Map<String, Double> openBuyNotionalBySymbol;
    private final double openBuyNotional;
    private final LlmSnapshotOptions snapshotOptions;
    private final FeeSchedule feeSchedule;
    private final double priceBoundPercent;
    private final int tick;

    public StrategyContext(String agentId,
                           Account account,
                           Map<String, Double> lastPrices,
                           Map<String, MarketDepth> depths,
                           Map<String, PriceBand> priceBands,
                           Map<String, List<Double>> priceHistory,
                           List<Long> activeOrderIds,
                           Set<String> activeOrderSymbols,
                           FeeSchedule feeSchedule,
                           double priceBoundPercent,
                           LlmSnapshotOptions snapshotOptions,
                           int tick) {
        this(agentId, account, lastPrices, depths, priceBands, priceHistory,
                activeOrderIds, activeOrderSymbols, feeSchedule, priceBoundPercent,
                snapshotOptions, tick, Map.of(), 0.0);
    }

    /**
     * Full constructor used by the simulation runner.
     *
     * <p>The extra pending-buy fields are the only order-book exposure the risk
     * layer needs: they let the position caps include buy orders that are
     * resting but not filled yet, without copying the whole order book.</p>
     *
     * @param openBuyNotionalBySymbol limit-price notional of resting buy orders,
     *                                per symbol
     * @param openBuyNotional         total limit-price notional of resting buys
     */
    public StrategyContext(String agentId,
                           Account account,
                           Map<String, Double> lastPrices,
                           Map<String, MarketDepth> depths,
                           Map<String, PriceBand> priceBands,
                           Map<String, List<Double>> priceHistory,
                           List<Long> activeOrderIds,
                           Set<String> activeOrderSymbols,
                           FeeSchedule feeSchedule,
                           double priceBoundPercent,
                           LlmSnapshotOptions snapshotOptions,
                           int tick,
                           Map<String, Double> openBuyNotionalBySymbol,
                           double openBuyNotional) {
        this(agentId, account, lastPrices, depths, priceBands, priceHistory,
                activeOrderIds, activeOrderSymbols, feeSchedule, priceBoundPercent,
                snapshotOptions, tick, openBuyNotionalBySymbol, openBuyNotional,
                List.of(), List.of());
    }

    /**
     * Full constructor used by the simulation runner for LLM agents.
     *
     * <p>{@code activeOrders} carries the owner's resting orders with price and
     * remaining quantity, and {@code recentTrades} carries the owner's latest
     * executions. Both are bounded by the runner and copied here; the LLM
     * prompt therefore never needs a second engine call.</p>
     *
     * @param activeOrders  resting orders owned by this agent
     * @param recentTrades  latest executions involving this agent, newest last
     */
    public StrategyContext(String agentId,
                           Account account,
                           Map<String, Double> lastPrices,
                           Map<String, MarketDepth> depths,
                           Map<String, PriceBand> priceBands,
                           Map<String, List<Double>> priceHistory,
                           List<Long> activeOrderIds,
                           Set<String> activeOrderSymbols,
                           FeeSchedule feeSchedule,
                           double priceBoundPercent,
                           LlmSnapshotOptions snapshotOptions,
                           int tick,
                           Map<String, Double> openBuyNotionalBySymbol,
                           double openBuyNotional,
                           List<ActiveOrderView> activeOrders,
                           List<Trade> recentTrades) {
        this(agentId, account, lastPrices, depths, priceBands, priceHistory,
                activeOrderIds, activeOrderSymbols, feeSchedule, priceBoundPercent,
                snapshotOptions, tick, openBuyNotionalBySymbol, openBuyNotional,
                activeOrders, recentTrades, Map.of());
    }

    /**
     * Full constructor including the current tick's per-symbol volume.
     *
     * @param tickVolumes shares executed in this tick per symbol
     */
    public StrategyContext(String agentId,
                           Account account,
                           Map<String, Double> lastPrices,
                           Map<String, MarketDepth> depths,
                           Map<String, PriceBand> priceBands,
                           Map<String, List<Double>> priceHistory,
                           List<Long> activeOrderIds,
                           Set<String> activeOrderSymbols,
                           FeeSchedule feeSchedule,
                           double priceBoundPercent,
                           LlmSnapshotOptions snapshotOptions,
                           int tick,
                           Map<String, Double> openBuyNotionalBySymbol,
                           double openBuyNotional,
                           List<ActiveOrderView> activeOrders,
                           List<Trade> recentTrades,
                           Map<String, Long> tickVolumes) {
        this.agentId = agentId;
        this.account = account.copy();
        this.lastPrices = Collections.unmodifiableMap(new LinkedHashMap<>(lastPrices));
        this.depths = Collections.unmodifiableMap(new LinkedHashMap<>(depths));
        this.priceBands = Collections.unmodifiableMap(new LinkedHashMap<>(priceBands));

        Map<String, List<Double>> historyCopy = new LinkedHashMap<>();
        for (Map.Entry<String, List<Double>> entry : priceHistory.entrySet()) {
            historyCopy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.priceHistory = Collections.unmodifiableMap(historyCopy);

        this.activeOrderIds = List.copyOf(activeOrderIds);
        this.activeOrderSymbols = Collections.unmodifiableSet(
                new LinkedHashSet<>(activeOrderSymbols));
        this.activeOrders = List.copyOf(activeOrders == null ? List.of() : activeOrders);
        this.recentTrades = List.copyOf(recentTrades == null ? List.of() : recentTrades);
        this.tickVolumes = Collections.unmodifiableMap(
                new LinkedHashMap<>(tickVolumes == null ? Map.of() : tickVolumes));
        this.openBuyNotionalBySymbol = Collections.unmodifiableMap(
                new LinkedHashMap<>(openBuyNotionalBySymbol));
        this.openBuyNotional = Math.max(0.0, openBuyNotional);
        this.feeSchedule = feeSchedule;
        this.priceBoundPercent = priceBoundPercent;
        this.snapshotOptions = snapshotOptions;
        this.tick = tick;
    }

    public String getAgentId() {
        return agentId;
    }

    /**
     * @return snapshot of this agent's cash and positions
     */
    public Account getAccount() {
        return account;
    }

    public Map<String, Integer> getAvailableHoldings() {
        return account.getAvailableHoldings();
    }

    public double getEquity() {
        return account.getEquity(lastPrices);
    }

    /**
     * @return last traded price per symbol; covers the whole configured universe
     */
    public Map<String, Double> getLastPrices() {
        return lastPrices;
    }

    public List<String> getSymbols() {
        return List.copyOf(lastPrices.keySet());
    }

    /**
     * @return compact depth per symbol, at most a few levels per side
     */
    public Map<String, MarketDepth> getDepths() {
        return depths;
    }

    public MarketDepth getDepth(String symbol) {
        MarketDepth depth = depths.get(symbol);
        if (depth == null) {
            throw new IllegalArgumentException("Unknown symbol in context: " + symbol);
        }
        return depth;
    }

    /**
     * @return own resting order ids at decision time (empty when the
     *         cancel-before-decide flag removed them)
     */
    public List<Long> getActiveOrderIds() {
        return activeOrderIds;
    }

    /**
     * @return symbols on which this agent currently has active orders
     */
    public Set<String> getActiveOrderSymbols() {
        return activeOrderSymbols;
    }

    /**
     * @return own resting orders with side, price and remaining quantity, as
     *         copied at decision time
     */
    public List<ActiveOrderView> getActiveOrders() {
        return activeOrders;
    }

    /**
     * @return latest executions involving this agent, newest last
     */
    public List<Trade> getRecentTrades() {
        return recentTrades;
    }

    /**
     * @return shares executed in the current tick, per symbol
     */
    public Map<String, Long> getTickVolumes() {
        return tickVolumes;
    }

    /**
     * @return limit-price notional of this agent's resting buy orders, per
     *         symbol; used by the risk caps so pending orders cannot stack
     */
    public Map<String, Double> getOpenBuyNotionalBySymbol() {
        return openBuyNotionalBySymbol;
    }

    /**
     * @return total limit-price notional of this agent's resting buy orders
     */
    public double getOpenBuyNotional() {
        return openBuyNotional;
    }

    /**
     * @return current daily price band per symbol
     */
    public Map<String, PriceBand> getPriceBands() {
        return priceBands;
    }

    public PriceBand getPriceBand(String symbol) {
        PriceBand band = priceBands.get(symbol);
        if (band == null) {
            throw new IllegalArgumentException("Unknown symbol in context: " + symbol);
        }
        return band;
    }

    /**
     * @return recent last prices per symbol, oldest first; each list is capped
     *         by the runner
     */
    public Map<String, List<Double>> getPriceHistory() {
        return priceHistory;
    }

    public FeeSchedule getFeeSchedule() {
        return feeSchedule;
    }

    public double getPriceBoundPercent() {
        return priceBoundPercent;
    }

    /**
     * @return 1-based simulation step
     */
    public int getTick() {
        return tick;
    }

    /**
     * @return the lowest plausible buy limit price, never below one cent
     */
    public double getMinPrice() {
        return 0.01;
    }

    /**
     * @return the highest buy price a strategy may quote for the given symbol,
     *         already clipped to the daily limit-up price
     */
    public double getMaxBuyPrice(String symbol) {
        double strategyBound = lastPrice(symbol) * (1.0 + priceBoundPercent / 100.0);
        return Math.min(strategyBound, getPriceBand(symbol).getLimitUp());
    }

    /**
     * @return the lowest sell price a strategy may quote for the given symbol,
     *         already clipped to the daily limit-down price
     */
    public double getMinSellPrice(String symbol) {
        double strategyBound = lastPrice(symbol) * (1.0 - priceBoundPercent / 100.0);
        return Math.max(Math.max(0.01, strategyBound),
                getPriceBand(symbol).getLimitDown());
    }

    /**
     * Clips a price into the stock's daily band.
     */
    public double clampToBand(String symbol, double price) {
        PriceBand band = getPriceBand(symbol);
        return Math.max(band.getLimitDown(), Math.min(band.getLimitUp(), price));
    }

    /**
     * @return how many shares the agent can afford, including buyer fees
     */
    public int maxAffordableBuyQuantity(double price) {
        if (!(price > 0)) {
            return 0;
        }
        double unitCost = price * feeSchedule.buyerReservationFactor();
        return (int) Math.floor(account.getAvailableCash() / unitCost);
    }

    /**
     * @return number of full 100-share lots the agent can afford at this price
     */
    public int maxAffordableBuyLots(double price) {
        return maxAffordableBuyQuantity(price) / TradingRules.BUY_LOT_SIZE;
    }

    /**
     * Builds the prompt-ready view used by an LLM agent.
     *
     * <p>Structure: agent value and holdings once, then one compact quote per
     * symbol under {@code market}. Every agent can see every symbol, so an LLM
     * can choose any stock; redundant multi-level book depth is not included,
     * only best bid/ask and the last few prices. That keeps the prompt small
     * while matching the maps the local strategies read.</p>
     *
     * @return a small ordered map safe to serialize into a prompt
     */
    public Map<String, Object> toLlmSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("agent", agentId);
        snapshot.put("tick", tick);

        // Legacy fields kept for backward compatibility with the iteration-5
        // snapshot contract (tests and external consumers rely on them).
        snapshot.put("cash", round(account.getAvailableCash()));
        snapshot.put("equity", round(getEquity()));
        snapshot.put("availableHoldings", account.getAvailableHoldings());
        snapshot.put("activeOrderIds", activeOrderIds);

        Map<String, Object> accountView = new LinkedHashMap<>();
        accountView.put("cash", round(account.getAvailableCash()));
        accountView.put("frozenCash", round(account.getFrozenCash()));
        accountView.put("equity", round(getEquity()));
        accountView.put("initialCash", round(account.getInitialCash()));
        accountView.put("returnPercent", round(account.getReturnRate(lastPrices)));
        snapshot.put("account", accountView);

        Map<String, Object> holdings = new LinkedHashMap<>();
        for (String symbol : lastPrices.keySet()) {
            int total = account.getTotalShares(symbol);
            if (total <= 0) {
                continue;
            }
            double last = lastPrices.get(symbol);
            double averageCost = account.getAverageCost(symbol);
            Map<String, Object> position = new LinkedHashMap<>();
            position.put("quantity", total);
            position.put("available", account.getAvailableShares(symbol));
            position.put("frozen", account.getFrozenShares(symbol));
            position.put("averageCost", round(averageCost));
            position.put("last", round(last));
            position.put("marketValue", round(total * last));
            position.put("unrealizedPnl", round((last - averageCost) * total));
            position.put("unrealizedPnlPercent",
                    averageCost > 0 ? round((last - averageCost) / averageCost * 100.0) : 0.0);
            holdings.put(symbol, position);
        }
        snapshot.put("holdings", holdings);

        List<Map<String, Object>> orders = new java.util.ArrayList<>(activeOrders.size());
        for (ActiveOrderView order : activeOrders) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("orderId", order.getOrderId());
            row.put("symbol", order.getSymbol());
            row.put("side", order.getSide().name());
            row.put("price", round(order.getPrice()));
            row.put("quantity", order.getRemainingQuantity());
            orders.add(row);
        }
        snapshot.put("activeOrders", orders);

        List<Map<String, Object>> trades = new java.util.ArrayList<>(recentTrades.size());
        for (Trade trade : recentTrades) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", trade.getTimestamp().toLocalTime().withNano(0).toString());
            row.put("symbol", trade.getSymbol());
            row.put("side", agentId.equals(trade.getBuyerId()) ? Side.BUY.name() : Side.SELL.name());
            row.put("price", round(trade.getPrice()));
            row.put("quantity", trade.getQuantity());
            trades.add(row);
        }
        snapshot.put("recentTrades", trades);

        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("buyLotSize", TradingRules.BUY_LOT_SIZE);
        rules.put("tPlus1", true);
        rules.put("orderType", "LIMIT");
        rules.put("fees", Map.of(
                "commissionRate", feeSchedule.getCommissionRate(),
                "stampTaxRate", feeSchedule.getStampTaxRate(),
                "transferFeeRate", feeSchedule.getTransferFeeRate()));
        snapshot.put("rules", rules);

        boolean compact = snapshotOptions.isCompact();
        Set<String> selected = new LinkedHashSet<>();
        if (!compact) {
            selected.addAll(lastPrices.keySet());
        } else {
            // Held symbols (available + frozen + T+1).
            for (String symbol : lastPrices.keySet()) {
                if (account.getTotalShares(symbol) > 0) {
                    selected.add(symbol);
                }
            }
            // Symbols with an active order.
            selected.addAll(activeOrderSymbols);
            // Top-N gainers by change versus the fixed preClose.
            lastPrices.keySet().stream()
                    .sorted(Comparator.comparingDouble(this::changePercent).reversed())
                    .limit(snapshotOptions.getTopGainers())
                    .forEach(selected::add);
        }

        Map<String, Object> market = new LinkedHashMap<>();
        for (String symbol : selected) {
            Double last = lastPrices.get(symbol);
            if (last == null) {
                continue;
            }
            MarketDepth depth = depths.get(symbol);
            PriceBand band = priceBands.get(symbol);

            Map<String, Object> quote = new LinkedHashMap<>();
            quote.put("last", round(last));
            quote.put("changePercent", round(changePercent(symbol)));
            quote.put("limitUp", band == null ? null : round(band.getLimitUp()));
            quote.put("limitDown", band == null ? null : round(band.getLimitDown()));
            quote.put("bestBid", depth != null && depth.hasBestBid()
                    ? round(depth.getBestBid()) : null);
            quote.put("bestAsk", depth != null && depth.hasBestAsk()
                    ? round(depth.getBestAsk()) : null);
            quote.put("volume", tickVolumes.getOrDefault(symbol, 0L));
            quote.put("recentPrices", recentPrices(symbol));
            market.put(symbol, quote);
        }
        snapshot.put("scope", compact ? "FILTERED" : "ALL");
        snapshot.put("market", market);
        return Collections.unmodifiableMap(snapshot);
    }

    private static double round(double value) {
        return Math.rint(value * 100.0) / 100.0;
    }

    private double changePercent(String symbol) {
        Double last = lastPrices.get(symbol);
        PriceBand band = priceBands.get(symbol);
        if (last == null || band == null || !(band.getPreClose() > 0)) {
            return 0.0;
        }
        return (last - band.getPreClose()) / band.getPreClose() * 100.0;
    }

    private List<Double> recentPrices(String symbol) {
        List<Double> history = priceHistory.getOrDefault(symbol, List.of());
        int from = Math.max(0, history.size() - LLM_RECENT_PRICES);
        return List.copyOf(history.subList(from, history.size()));
    }

    private double lastPrice(String symbol) {
        Double price = lastPrices.get(symbol);
        if (price == null) {
            throw new IllegalArgumentException("Unknown symbol in context: " + symbol);
        }
        return price;
    }

    @Override
    public String toString() {
        return "StrategyContext[agent=" + agentId + ", tick=" + tick
                + ", symbols=" + lastPrices.keySet() + ']';
    }
}
