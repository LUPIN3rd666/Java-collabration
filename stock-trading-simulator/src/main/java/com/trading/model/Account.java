package com.trading.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Cash and share balance of one market participant.
 *
 * <p>An account distinguishes between <em>available</em> and <em>frozen</em>
 * resources. When a limit order is accepted the engine reserves (freezes) the
 * cash needed for a buy order or the shares needed for a sell order. This
 * prevents a trader from spending the same dollar twice while an order is
 * resting in the book. When the order is executed the frozen amount is consumed;
 * when it is cancelled the frozen amount is released.</p>
 *
 * <p>A-share <strong>T+1</strong> rule: shares bought today are held in
 * {@link #todayBoughtShares} and cannot be sold until the next trading day.
 * {@link #applyDayRollover()} merges that bucket into the sellable shares at the
 * end of the day. Equity still counts T+1 shares because they are owned.</p>
 *
 * <p>All mutating and reading methods are {@code synchronized}, so an
 * {@code Account} can be inspected from a GUI thread while a trading thread is
 * updating it. The more complex invariants that span several accounts (for
 * example "cash leaves the buyer and arrives at the seller atomically") are
 * guarded by the lock inside {@code MatchingEngine}.</p>
 */
public final class Account {

    private static final double EPSILON = 1e-6;

    private final String traderId;
    private final double initialCash;

    /** Cash that can still be used for new orders. */
    private double availableCash;

    /** Cash reserved by resting buy orders. */
    private double frozenCash;

    /** Shares that can still be sold today. */
    private final Map<String, Integer> availableShares = new HashMap<>();

    /** Shares reserved by resting sell orders. */
    private final Map<String, Integer> frozenShares = new HashMap<>();

    /** Shares bought today; sellable only after the next day rollover. */
    private final Map<String, Integer> todayBoughtShares = new HashMap<>();

    /**
     * Weighted-average cost per share of each held symbol, including the
     * buyer's fees. Used by the risk layer for stop-loss decisions and by
     * reporting. The value is per share, so selling part of a position does
     * not change the remaining average cost.
     */
    private final Map<String, Double> averageCost = new HashMap<>();

    public Account(String traderId, double initialCash) {
        this.traderId = Objects.requireNonNull(traderId, "traderId");
        if (initialCash < 0 || !Double.isFinite(initialCash)) {
            throw new IllegalArgumentException("Initial cash must be finite and >= 0.");
        }
        this.initialCash = initialCash;
        this.availableCash = initialCash;
    }

    public String getTraderId() {
        return traderId;
    }

    public double getInitialCash() {
        return initialCash;
    }

    public synchronized double getAvailableCash() {
        return availableCash;
    }

    public synchronized double getFrozenCash() {
        return frozenCash;
    }

    /**
     * @return cash on the account, both available and frozen
     */
    public synchronized double getTotalCash() {
        return availableCash + frozenCash;
    }

    public synchronized int getAvailableShares(String symbol) {
        return availableShares.getOrDefault(symbol, 0);
    }

    public synchronized int getFrozenShares(String symbol) {
        return frozenShares.getOrDefault(symbol, 0);
    }

    /**
     * @return shares bought today that cannot be sold yet
     */
    public synchronized int getTodayBoughtShares(String symbol) {
        return todayBoughtShares.getOrDefault(symbol, 0);
    }

    /**
     * @return shares owned: available + frozen + bought today (T+1)
     */
    public synchronized int getTotalShares(String symbol) {
        return getAvailableShares(symbol)
                + getFrozenShares(symbol)
                + getTodayBoughtShares(symbol);
    }

    /**
     * @param symbol stock ticker
     * @return weighted-average cost per share, including buy fees; {@code 0}
     *         when the position is empty or its cost was never recorded
     */
    public synchronized double getAverageCost(String symbol) {
        return averageCost.getOrDefault(symbol, 0.0);
    }

    /**
     * @param symbol stock ticker
     * @return total book cost of the position, i.e. average cost times shares
     */
    public synchronized double getPositionCost(String symbol) {
        return getAverageCost(symbol) * getTotalShares(symbol);
    }

    /**
     * @return an immutable copy of the average-cost map
     */
    public synchronized Map<String, Double> getAverageCosts() {
        return Collections.unmodifiableMap(new TreeMap<>(averageCost));
    }

    /**
     * @return an immutable copy of the available holdings
     */
    public synchronized Map<String, Integer> getAvailableHoldings() {
        return Collections.unmodifiableMap(new TreeMap<>(availableShares));
    }

    /**
     * @return an immutable copy of the frozen holdings
     */
    public synchronized Map<String, Integer> getFrozenHoldings() {
        return Collections.unmodifiableMap(new TreeMap<>(frozenShares));
    }

    /**
     * @return an immutable copy of the T+1 holdings
     */
    public synchronized Map<String, Integer> getTodayBoughtHoldings() {
        return Collections.unmodifiableMap(new TreeMap<>(todayBoughtShares));
    }

    // ------------------------------------------------------------------
    // Cash operations
    // ------------------------------------------------------------------

    /**
     * Moves cash from the available bucket to the frozen bucket.
     *
     * @param amount strictly positive amount
     * @throws IllegalStateException when the available cash is insufficient
     */
    public synchronized void reserveCash(double amount) {
        requirePositive(amount, "reserve amount");
        if (availableCash + EPSILON < amount) {
            throw new IllegalStateException("Not enough available cash to reserve " + amount);
        }
        availableCash -= amount;
        frozenCash += amount;
    }

    /**
     * Moves cash from the frozen bucket back to the available bucket.
     *
     * @param amount strictly positive amount
     */
    public synchronized void releaseCash(double amount) {
        requirePositive(amount, "release amount");
        if (frozenCash + EPSILON < amount) {
            throw new IllegalStateException("Not enough frozen cash to release " + amount);
        }
        frozenCash -= amount;
        availableCash += amount;
    }

    /**
     * Settles the buy side of an execution.
     *
     * <p>{@code reserved} was frozen when the order was accepted at its limit
     * price (notional plus buyer fees); {@code paid} is the actual cash handed
     * over, i.e. notional plus actual fees. A trade always happens at the
     * resting order's price, so {@code paid} is never larger than
     * {@code reserved}; any difference is credited back to the buyer.</p>
     *
     * @param reserved cash that was frozen for the executed shares
     * @param paid     actual cash paid, including the buyer's fees
     */
    public synchronized void settleBuy(double reserved, double paid) {
        requireNonNegative(reserved, "reserved cash");
        requireNonNegative(paid, "paid cash");
        if (frozenCash + EPSILON < reserved) {
            throw new IllegalStateException("Frozen cash is smaller than the reserved amount");
        }
        frozenCash -= reserved;
        availableCash += reserved - paid;
    }

    public synchronized void addCash(double amount) {
        requireNonNegative(amount, "amount");
        availableCash += amount;
    }

    /**
     * Takes cash out of the account without freezing it first. Only used to
     * settle the initial share endowment in the bootstrap phase.
     */
    public synchronized void withdrawCash(double amount) {
        requireNonNegative(amount, "amount");
        if (availableCash + EPSILON < amount) {
            throw new IllegalStateException("Not enough available cash to withdraw " + amount);
        }
        availableCash -= amount;
    }

    // ------------------------------------------------------------------
    // Share operations
    // ------------------------------------------------------------------

    /**
     * Moves shares from the available bucket to the frozen bucket.
     *
     * <p>Only shares that are tradable today can be reserved. T+1 shares bought
     * earlier today stay locked until {@link #applyDayRollover()}.</p>
     */
    public synchronized void reserveShares(String symbol, int quantity) {
        requirePositive(quantity, "reserve quantity");
        int available = getAvailableShares(symbol);
        if (available < quantity) {
            int locked = getTodayBoughtShares(symbol);
            String hint = locked > 0
                    ? " (" + locked + " shares are T+1 locked until the next trading day)"
                    : "";
            throw new IllegalStateException(
                    "Not enough available shares of " + symbol + " to reserve "
                            + quantity + hint);
        }
        setShare(availableShares, symbol, available - quantity);
        setShare(frozenShares, symbol, getFrozenShares(symbol) + quantity);
    }

    /**
     * Moves shares from the frozen bucket back to the available bucket.
     */
    public synchronized void releaseShares(String symbol, int quantity) {
        requirePositive(quantity, "release quantity");
        int frozen = getFrozenShares(symbol);
        if (frozen < quantity) {
            throw new IllegalStateException(
                    "Not enough frozen shares of " + symbol + " to release " + quantity);
        }
        setShare(frozenShares, symbol, frozen - quantity);
        setShare(availableShares, symbol, getAvailableShares(symbol) + quantity);
    }

    /**
     * Settles the sell side of an execution: the frozen shares are consumed and
     * the net proceeds (notional minus the seller's fees) are credited.
     *
     * @param symbol   traded symbol
     * @param quantity executed shares
     * @param received cash received from the buyer after deducting seller fees
     */
    public synchronized void settleSell(String symbol, int quantity, double received) {
        requirePositive(quantity, "quantity");
        requireNonNegative(received, "received cash");
        int frozen = getFrozenShares(symbol);
        if (frozen < quantity) {
            throw new IllegalStateException(
                    "Not enough frozen shares of " + symbol + " to settle " + quantity);
        }
        setShare(frozenShares, symbol, frozen - quantity);
        availableCash += received;
        dropCostIfEmpty(symbol);
    }

    /**
     * Adds shares that were not bought on the market (initial endowment).
     * The cost basis is left untouched; use the overload with a unit cost when
     * the shares have a known acquisition price.
     */
    public synchronized void addShares(String symbol, int quantity) {
        requirePositive(quantity, "quantity");
        setShare(availableShares, symbol, getAvailableShares(symbol) + quantity);
    }

    /**
     * Adds shares together with their acquisition cost, used by the bootstrap
     * endowment so that the stop-loss rule has a meaningful reference price.
     */
    public synchronized void addShares(String symbol, int quantity, double unitCost) {
        requirePositive(quantity, "quantity");
        if (unitCost > 0 && Double.isFinite(unitCost)) {
            updateAverageCost(symbol, quantity, unitCost);
        }
        setShare(availableShares, symbol, getAvailableShares(symbol) + quantity);
    }

    /**
     * Credits shares bought on the market. Under T+1 they are locked until the
     * next day rollover.
     */
    public synchronized void addBoughtShares(String symbol, int quantity) {
        requirePositive(quantity, "quantity");
        setShare(todayBoughtShares, symbol, getTodayBoughtShares(symbol) + quantity);
    }

    /**
     * Credits bought shares and records their unit cost (including fees).
     */
    public synchronized void addBoughtShares(String symbol, int quantity, double unitCost) {
        requirePositive(quantity, "quantity");
        if (unitCost > 0 && Double.isFinite(unitCost)) {
            updateAverageCost(symbol, quantity, unitCost);
        }
        setShare(todayBoughtShares, symbol, getTodayBoughtShares(symbol) + quantity);
    }

    /**
     * Removes available shares (used for the initial endowment bookkeeping).
     */
    public synchronized void removeShares(String symbol, int quantity) {
        requireNonNegative(quantity, "quantity");
        int available = getAvailableShares(symbol);
        if (available < quantity) {
            throw new IllegalStateException("Not enough available shares of " + symbol);
        }
        setShare(availableShares, symbol, available - quantity);
        dropCostIfEmpty(symbol);
    }

    /**
     * End-of-day T+1 settlement: every share bought today becomes sellable.
     */
    public synchronized void applyDayRollover() {
        for (Map.Entry<String, Integer> entry : todayBoughtShares.entrySet()) {
            setShare(availableShares, entry.getKey(),
                    getAvailableShares(entry.getKey()) + entry.getValue());
        }
        todayBoughtShares.clear();
    }

    // ------------------------------------------------------------------
    // Performance
    // ------------------------------------------------------------------

    /**
     * @param lastPrices current market price per symbol
     * @return total equity = cash (available + frozen) + shares (available +
     *         frozen + T+1) valued at the last price
     */
    public synchronized double getEquity(Map<String, Double> lastPrices) {
        double equity = availableCash + frozenCash;
        for (Map.Entry<String, Integer> entry : availableShares.entrySet()) {
            equity += entry.getValue() * priceOf(lastPrices, entry.getKey());
        }
        for (Map.Entry<String, Integer> entry : frozenShares.entrySet()) {
            equity += entry.getValue() * priceOf(lastPrices, entry.getKey());
        }
        for (Map.Entry<String, Integer> entry : todayBoughtShares.entrySet()) {
            equity += entry.getValue() * priceOf(lastPrices, entry.getKey());
        }
        return equity;
    }

    /**
     * @param lastPrices current market price per symbol
     * @return percentage return relative to the initial cash
     */
    public synchronized double getReturnRate(Map<String, Double> lastPrices) {
        if (initialCash == 0) {
            return 0.0;
        }
        return (getEquity(lastPrices) - initialCash) / initialCash * 100.0;
    }

    public synchronized boolean hasSufficientCash(double amount) {
        return availableCash + EPSILON >= amount;
    }

    /**
     * @return an independent snapshot, safe to hand to another thread
     */
    public synchronized Account copy() {
        Account copy = new Account(traderId, initialCash);
        copy.availableCash = availableCash;
        copy.frozenCash = frozenCash;
        copy.availableShares.putAll(availableShares);
        copy.frozenShares.putAll(frozenShares);
        copy.todayBoughtShares.putAll(todayBoughtShares);
        copy.averageCost.putAll(averageCost);
        return copy;
    }

    /**
     * Updates the weighted-average cost after a purchase.
     *
     * <p>When the previous cost is unknown (zero, e.g. shares added by an old
     * caller without a price), the new purchase price is used as the reference
     * for the whole position. The engine and the bootstrap always pass a price,
     * so this fallback only affects ad-hoc test setups.</p>
     */
    private void updateAverageCost(String symbol, int quantity, double unitCost) {
        int heldBefore = getTotalShares(symbol);
        double oldAverage = averageCost.getOrDefault(symbol, 0.0);
        if (heldBefore <= 0 || oldAverage <= 0) {
            averageCost.put(symbol, unitCost);
            return;
        }
        double newAverage = (oldAverage * heldBefore + unitCost * quantity)
                / (heldBefore + quantity);
        averageCost.put(symbol, newAverage);
    }

    /**
     * Drops the cost entry when the last share is gone; the per-share average
     * is unchanged by a partial sale. Must be called <em>after</em> the shares
     * have been removed.
     */
    private void dropCostIfEmpty(String symbol) {
        if (getTotalShares(symbol) <= 0) {
            averageCost.remove(symbol);
        }
    }

    private static double priceOf(Map<String, Double> prices, String symbol) {
        Double price = prices.get(symbol);
        return price == null ? 0.0 : price;
    }

    private static void setShare(Map<String, Integer> map, String symbol, int quantity) {
        if (quantity == 0) {
            map.remove(symbol);
        } else {
            map.put(symbol, quantity);
        }
    }

    private static void requirePositive(double value, String what) {
        if (!(value > 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be positive and finite: " + value);
        }
    }

    private static void requireNonNegative(double value, String what) {
        if (value < 0 || !Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be non-negative and finite: " + value);
        }
    }

    private static void requireNonNegative(int value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(what + " must be non-negative: " + value);
        }
    }

    private static void requirePositive(int value, String what) {
        if (value <= 0) {
            throw new IllegalArgumentException(what + " must be positive: " + value);
        }
    }

    @Override
    public String toString() {
        return traderId + "[cash=" + availableCash + ", frozen=" + frozenCash
                + ", shares=" + availableShares
                + ", t+1=" + todayBoughtShares + ']';
    }
}
