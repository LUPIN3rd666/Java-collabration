package com.trading.engine;

import com.trading.model.Account;
import com.trading.model.ClosedTrade;
import com.trading.model.FeeSchedule;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.PriceBand;
import com.trading.model.Rationale;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.model.TradingRules;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Continuous double-auction matching engine with A-share trading rules.
 *
 * <p>The engine owns one {@link OrderBook} per symbol and the {@link Account} of
 * every participant. Orders are matched by <strong>price-time priority</strong>:
 * an incoming order walks the opposite side of the book from the best price
 * outwards, and trades are always executed at the resting order's price
 * ("passive pricing").</p>
 *
 * <p>A-share rules enforced here:</p>
 * <ul>
 *   <li><strong>price limit</strong>: an order outside the daily band
 *       (±10%, or ±5% for an ST stock) is rejected. The band is derived from
 *       the previous close, which is updated at every day rollover;</li>
 *   <li><strong>buy lot</strong>: a buy order must be a multiple of 100
 *       shares; odd-lot selling is allowed;</li>
 *   <li><strong>fees</strong>: commission and transfer fee on both sides,
 *       stamp tax on the seller only;</li>
 *   <li><strong>T+1</strong>: bought shares are locked until the day rollover,
 *       which also cancels every resting order and releases its reservation;</li>
 *   <li><strong>self-trade</strong>: allowed, as on the exchange.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * <p>All state transitions run under one <em>fair</em> {@link ReentrantLock}.
 * This is the simplest correct design: an order is matched, both accounts are
 * updated and the trade is recorded as one atomic step. Read-only access goes
 * through the same lock and returns immutable snapshots or {@code synchronized}
 * accounts. Listeners are notified after the lock is released.</p>
 */
public final class MatchingEngine {

    private static final double EPSILON = 1e-9;
    private static final double PRICE_TICK = 0.01;

    private final Map<String, OrderBook> books = new LinkedHashMap<>();
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Map<String, Double> lastPrices = new LinkedHashMap<>();
    private final Map<String, Double> preClosePrices = new LinkedHashMap<>();
    private final Set<String> stSymbols;
    private final FeeSchedule feeSchedule;

    private final List<Trade> trades = new ArrayList<>();
    private final List<ClosedTrade> closedTrades = new ArrayList<>();
    /** Volume executed since the runner last reset the tick, per symbol. */
    private final Map<String, Long> tickVolume = new LinkedHashMap<>();
    private final Map<Long, Order> activeOrders = new HashMap<>();

    private final List<MatchingEngineListener> listeners = new CopyOnWriteArrayList<>();
    private final ReentrantLock lock = new ReentrantLock(true);

    private long nextOrderId = 1;
    private long nextTradeId = 1;
    private long nextSequence = 1;

    /**
     * Creates a frictionless engine without ST stocks. Useful for tests and for
     * a plain market simulation.
     *
     * @param initialPrices symbol to opening (and first previous close) price
     */
    public MatchingEngine(Map<String, Double> initialPrices) {
        this(initialPrices, Set.of(), FeeSchedule.ZERO);
    }

    /**
     * @param initialPrices symbol to opening price; insertion order is kept
     * @param stSymbols     symbols that carry the special-treatment 5% band
     * @param feeSchedule   transaction-cost rules, {@code null} means no fees
     */
    public MatchingEngine(Map<String, Double> initialPrices,
                          Set<String> stSymbols,
                          FeeSchedule feeSchedule) {
        if (initialPrices == null || initialPrices.isEmpty()) {
            throw new IllegalArgumentException("At least one stock must be configured.");
        }

        Set<String> normalizedSt = new LinkedHashSet<>();
        if (stSymbols != null) {
            for (String symbol : stSymbols) {
                if (symbol != null && !symbol.isBlank()) {
                    normalizedSt.add(symbol.trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        this.stSymbols = Collections.unmodifiableSet(normalizedSt);
        this.feeSchedule = feeSchedule == null ? FeeSchedule.ZERO : feeSchedule;

        for (Map.Entry<String, Double> entry : initialPrices.entrySet()) {
            String symbol = entry.getKey();
            Double price = entry.getValue();
            if (symbol == null || symbol.isBlank()) {
                throw new IllegalArgumentException("Stock symbol must not be blank.");
            }
            if (price == null || !(price > 0) || !Double.isFinite(price)) {
                throw new IllegalArgumentException("Initial price of " + symbol + " must be positive.");
            }
            books.put(symbol, new OrderBook(symbol));
            lastPrices.put(symbol, price);
            preClosePrices.put(symbol, price);
        }

        for (String stSymbol : normalizedSt) {
            if (!books.containsKey(stSymbol)) {
                throw new IllegalArgumentException(
                        "ST flag refers to an unknown symbol: " + stSymbol);
            }
        }
    }

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    /**
     * Registers a new trading account.
     *
     * @throws TradingException with reason {@code DUPLICATE_TRADER} if the id is taken
     */
    public void addAccount(String traderId, double initialCash) {
        lock.lock();
        try {
            if (accounts.containsKey(traderId)) {
                throw new TradingException(TradingException.Reason.DUPLICATE_TRADER,
                        "Trader already exists: " + traderId);
            }
            accounts.put(traderId, new Account(traderId, initialCash));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Gives an account an initial position, paid for at a reference price. The
     * cash leaves the account, so the equity of the agent does not change.
     *
     * <p>This is a bootstrap operation, not a market trade, so it does not
     * appear in the trade history and does not pay fees.</p>
     */
    public void endowShares(String traderId, String symbol, int quantity, double referencePrice) {
        lock.lock();
        try {
            Account account = requireAccount(traderId);
            requireBook(symbol);
            requirePositiveQuantity(quantity);
            if (!(referencePrice > 0) || !Double.isFinite(referencePrice)) {
                throw new TradingException(TradingException.Reason.INVALID_PRICE,
                        "Reference price must be positive: " + referencePrice);
            }
            double cost = referencePrice * quantity;
            if (!account.hasSufficientCash(cost)) {
                throw new TradingException(TradingException.Reason.INSUFFICIENT_CASH,
                        String.format("Not enough cash to endow %d %s to %s", quantity, symbol, traderId));
            }
            account.withdrawCash(cost);
            account.addShares(symbol, quantity, referencePrice);
        } finally {
            lock.unlock();
        }
    }

    // ------------------------------------------------------------------
    // Order entry
    // ------------------------------------------------------------------

    /**
     * Applies an exogenous price gap to one stock, or to every stock when
     * {@code symbol} is {@code null}.
     *
     * <p>Only {@code lastPrice} changes. The previous close is <strong>not</strong>
     * modified: A-share preClose is fixed for the whole trading day. The target
     * price is therefore clipped to the stock's existing daily band, so a shock
     * can reach limit-down or limit-up but never break through it. Resting orders
     * are left untouched and keep matching at their original prices.</p>
     *
     * @param symbol             stock ticker, or {@code null} for all stocks
     * @param priceChangePercent signed percentage, e.g. {@code -8.0}
     * @return one result per affected symbol, including clamp information
     */
    public List<PriceShockResult> applyPriceShock(String symbol, double priceChangePercent) {
        if (!Double.isFinite(priceChangePercent) || priceChangePercent <= -100.0) {
            throw new TradingException(TradingException.Reason.INVALID_ARGUMENT,
                    "Price shock percent must be finite and > -100: " + priceChangePercent);
        }

        lock.lock();
        try {
            List<String> targets;
            if (symbol == null) {
                targets = new ArrayList<>(books.keySet());
            } else {
                requireBook(symbol);
                targets = List.of(symbol);
            }

            List<PriceShockResult> results = new ArrayList<>(targets.size());
            double factor = 1.0 + priceChangePercent / 100.0;
            for (String target : targets) {
                double previous = lastPrices.get(target);
                PriceBand band = buildPriceBand(target);
                double requestedPrice = TradingRules.roundToCent(previous * factor);
                double newPrice = Math.max(band.getLimitDown(),
                        Math.min(band.getLimitUp(), requestedPrice));
                if (newPrice < 0.01) {
                    newPrice = 0.01;
                }
                boolean clamped = Math.abs(newPrice - requestedPrice) > 1e-9;
                lastPrices.put(target, newPrice);

                double appliedPercent = (newPrice - band.getPreClose())
                        / band.getPreClose() * 100.0;
                results.add(new PriceShockResult(target, priceChangePercent, appliedPercent,
                        previous, newPrice, band.getLimitUp(), band.getLimitDown(), clamped));
            }
            return List.copyOf(results);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Validates, reserves and matches a limit order.
     *
     * <p>Validation now includes the A-share price band and the 100-share buy
     * lot. Cash (buy) or shares (sell) are frozen before matching, so a resting
     * order can never spend resources that a later order also relies on.</p>
     *
     * @return the order after matching; it is either filled, partially filled
     *         and resting, or resting untouched
     * @throws TradingException when the order is invalid or not affordable
     */
    public Order submitLimitOrder(String traderId, String symbol, Side side,
                                  double price, int quantity) {
        return submitLimitOrder(traderId, symbol, side, price, quantity, "");
    }

    /**
     * Same as {@link #submitLimitOrder(String, String, Side, double, int)}, but
     * persists a caller-supplied structured rationale.
     *
     * <p>Every attempt consumes one id from the order sequence, including
     * rejected attempts. That keeps {@code orders.csv} auditable: accepted,
     * cancelled and rejected rows can be joined by a unique id. The rationale
     * is normalised to {@code key=value;...} and bounded to 500 characters; a
     * blank value gets a minimal {@code trader/symbol/side/price/quantity}
     * record instead of an empty field.</p>
     *
     * @param rationale structured explanation, may be blank
     */
    public Order submitLimitOrder(String traderId, String symbol, Side side,
                                  double price, int quantity, String rationale) {
        List<Trade> executed = new ArrayList<>();
        Order order = null;
        OrderRejection rejection = null;

        lock.lock();
        try {
            long orderId = nextOrderId++;
            String effectiveRationale = rationale == null || rationale.isBlank()
                    ? defaultRationale(traderId, symbol, side, price, quantity)
                    : Rationale.truncate(rationale);

            try {
                order = submitValidated(orderId, traderId, symbol, side, price, quantity,
                        effectiveRationale, executed);
            } catch (TradingException ex) {
                rejection = buildRejection(orderId, traderId, symbol, side, price, quantity,
                        effectiveRationale, ex);
                throw ex;
            }
        } finally {
            lock.unlock();
            if (rejection != null) {
                notifyRejected(rejection);
            }
        }

        if (order == null) {
            throw new IllegalStateException("Order submission produced no order and no rejection");
        }
        notifyAccepted(order);
        notifyTrades(executed);
        return order;
    }

    /**
     * Validates, reserves and matches one order while the engine lock is held.
     */
    private Order submitValidated(long orderId, String traderId, String symbol, Side side,
                                  double price, int quantity, String rationale,
                                  List<Trade> executed) {
        Account account = requireAccount(traderId);
        OrderBook book = requireBook(symbol);
        requireValidPrice(price);
        requirePositiveQuantity(quantity);
        if (side == null) {
            throw new TradingException(TradingException.Reason.INVALID_ARGUMENT, "Side is required.");
        }
        if (side == Side.BUY) {
            requireBuyLot(quantity);
        }

        PriceBand band = buildPriceBand(symbol);
        if (!band.isWithin(price)) {
            throw new TradingException(TradingException.Reason.PRICE_LIMIT_EXCEEDED,
                    String.format(Locale.US,
                            "%s limit %.2f is outside the %.0f%% band [%.2f, %.2f] "
                                    + "(preClose %.2f%s)",
                            symbol, price, band.getLimitPercent(),
                            band.getLimitDown(), band.getLimitUp(),
                            band.getPreClose(), band.isSt() ? ", ST" : ""));
        }

        if (side == Side.BUY) {
            double requiredCash = price * quantity * feeSchedule.buyerReservationFactor();
            if (!account.hasSufficientCash(requiredCash)) {
                throw new TradingException(TradingException.Reason.INSUFFICIENT_CASH,
                        String.format(Locale.US,
                                "Insufficient cash for %s: need %.2f incl. fees, available %.2f",
                                traderId, requiredCash, account.getAvailableCash()));
            }
            account.reserveCash(requiredCash);
        } else {
            if (account.getAvailableShares(symbol) < quantity) {
                throw new TradingException(TradingException.Reason.INSUFFICIENT_SHARES,
                        String.format("Insufficient %s shares for %s: need %d, sellable %d",
                                symbol, traderId, quantity, account.getAvailableShares(symbol)));
            }
            account.reserveShares(symbol, quantity);
        }

        Order order = new Order(orderId, traderId, symbol, side, price, quantity,
                nextSequence++, rationale);

        try {
            match(order, book, executed);
            if (order.getRemainingQuantity() > 0) {
                book.add(order);
                activeOrders.put(order.getId(), order);
            }
        } catch (RuntimeException matchingFailure) {
            // Defensive: release whatever is left of this order's reservation
            // so a bug cannot silently lock the account's cash or shares.
            if (order.isActive()) {
                order.cancel();
                releaseReservation(order);
            }
            throw matchingFailure;
        }
        return order;
    }

    /**
     * Builds a minimal structured rationale for callers that do not supply one.
     */
    private static String defaultRationale(String traderId, String symbol, Side side,
                                           double price, int quantity) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("trader", traderId);
        attributes.put("symbol", symbol);
        attributes.put("side", side == null ? "" : side.name());
        attributes.put("price", formatPrice(price));
        attributes.put("quantity", String.valueOf(quantity));
        attributes.put("source", "engine");
        return Rationale.format(attributes);
    }

    private static OrderRejection buildRejection(long orderId, String traderId, String symbol,
                                                 Side side, double price, int quantity,
                                                 String rationale, TradingException ex) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("status", "REJECTED");
        attributes.put("reason", ex.getReason() == null ? "INVALID_ARGUMENT" : ex.getReason().name());
        attributes.put("message", ex.getMessage());
        return new OrderRejection(orderId, traderId, symbol, side, price, quantity,
                ex.getReason(), ex.getMessage(), Rationale.append(rationale, attributes),
                LocalDateTime.now());
    }

    private static String formatPrice(double price) {
        return Double.isFinite(price) ? String.format(Locale.US, "%.2f", price)
                : String.valueOf(price);
    }

    /**
     * Withdraws a resting order and releases its reservation.
     *
     * @param orderId  id of the order to cancel
     * @param traderId id of the trader requesting the cancellation
     * @return {@code true} when the order was cancelled
     * @throws TradingException when the order is unknown, owned by somebody else
     *                          or no longer active
     */
    public boolean cancelOrder(long orderId, String traderId) {
        Order cancelled;
        lock.lock();
        try {
            Order order = activeOrders.get(orderId);
            if (order == null) {
                throw new TradingException(TradingException.Reason.ORDER_NOT_FOUND,
                        "No active order with id " + orderId);
            }
            if (!order.getTraderId().equals(traderId)) {
                throw new TradingException(TradingException.Reason.ORDER_NOT_OWNED,
                        "Order " + orderId + " does not belong to " + traderId);
            }
            if (!order.isActive()) {
                throw new TradingException(TradingException.Reason.ORDER_NOT_ACTIVE,
                        "Order " + orderId + " is already " + order.getStatus());
            }
            books.get(order.getSymbol()).remove(order);
            releaseReservation(order);
            order.cancel();
            activeOrders.remove(orderId);
            cancelled = order;
        } finally {
            lock.unlock();
        }

        for (MatchingEngineListener listener : listeners) {
            listener.onOrderCancelled(cancelled);
        }
        return true;
    }

    /**
     * Closes the trading day.
     *
     * <p>Every active order is cancelled and its frozen cash/shares released;
     * T+1 shares bought during the day become sellable; and each stock's
     * previous close becomes its last traded price, which fixes the price band
     * of the next day.</p>
     *
     * @return number of orders cancelled by the rollover
     */
    public int rolloverDay() {
        List<Order> cancelled = new ArrayList<>();

        lock.lock();
        try {
            for (Order order : new ArrayList<>(activeOrders.values())) {
                OrderBook book = books.get(order.getSymbol());
                if (book != null) {
                    book.remove(order);
                }
                releaseReservation(order);
                order.cancel();
                activeOrders.remove(order.getId());
                cancelled.add(order);
            }

            for (Account account : accounts.values()) {
                account.applyDayRollover();
            }

            for (String symbol : books.keySet()) {
                preClosePrices.put(symbol, lastPrices.get(symbol));
            }
        } finally {
            lock.unlock();
        }

        for (Order order : cancelled) {
            for (MatchingEngineListener listener : listeners) {
                listener.onOrderCancelled(order);
            }
        }
        return cancelled.size();
    }

    /**
     * @return {@code true} when the order is resting in a book
     */
    public boolean isActive(long orderId) {
        lock.lock();
        try {
            return activeOrders.containsKey(orderId);
        } finally {
            lock.unlock();
        }
    }

    // ------------------------------------------------------------------
    // Matching
    // ------------------------------------------------------------------

    private void match(Order incoming, OrderBook book, List<Trade> executed) {
        Side opposite = incoming.getSide().opposite();

        while (incoming.getRemainingQuantity() > 0) {
            Order best = book.peekBest(opposite);
            if (best == null || !canMatch(incoming, best)) {
                break;
            }

            book.pollBest(opposite);

            // A-share rule: self-trading is allowed, so the order is executed
            // even when both sides belong to the same trader.
            execute(incoming, best, book, executed);
        }
    }

    /**
     * Executes one fill between an incoming order and the best resting order,
     * including the transaction costs of both sides.
     */
    private void execute(Order incoming, Order resting, OrderBook book, List<Trade> executed) {
        int quantity = Math.min(incoming.getRemainingQuantity(), resting.getRemainingQuantity());
        double tradePrice = resting.getPrice();

        Order buyOrder = incoming.getSide() == Side.BUY ? incoming : resting;
        Order sellOrder = incoming.getSide() == Side.SELL ? incoming : resting;

        Account buyer = requireAccount(buyOrder.getTraderId());
        Account seller = requireAccount(sellOrder.getTraderId());

        double notional = tradePrice * quantity;
        double buyerFee = feeSchedule.buyerFee(notional);
        double sellerFee = feeSchedule.sellerFee(notional);

        // Capture the seller's weighted-average cost before ANY account mutation.
        // A self-trade updates the same account's cost when the buyer leg is added,
        // so reading it later would mix the new fill into the realized-P&L basis.
        double sellerAverageCost = seller.getAverageCost(incoming.getSymbol());

        // The buyer froze notional + fees at its own limit price; the actual
        // outlay uses the trade price and the actual fees.
        double reserved = buyOrder.getPrice() * quantity * feeSchedule.buyerReservationFactor();
        buyer.settleBuy(reserved, notional + buyerFee);
        // Cost basis includes the buyer's fees, so the stop-loss uses the true
        // break-even price rather than the raw execution price.
        double unitCost = (notional + buyerFee) / quantity;
        buyer.addBoughtShares(incoming.getSymbol(), quantity, unitCost);

        seller.settleSell(incoming.getSymbol(), quantity, notional - sellerFee);

        if (sellerAverageCost > 0) {
            double realizedPnl = (tradePrice - sellerAverageCost) * quantity - sellerFee;
            closedTrades.add(new ClosedTrade(seller.getTraderId(), incoming.getSymbol(),
                    quantity, sellerAverageCost, tradePrice, realizedPnl,
                    LocalDateTime.now()));
        }

        incoming.fill(quantity);
        resting.fill(quantity);

        if (resting.isActive()) {
            book.add(resting);
        } else {
            activeOrders.remove(resting.getId());
        }

        double buyerCommission = feeSchedule.commission(notional);
        double sellerCommission = feeSchedule.commission(notional);
        double buyerTransferFee = feeSchedule.transferFee(notional);
        double sellerTransferFee = feeSchedule.transferFee(notional);
        double sellerStampTax = feeSchedule.stampTax(notional, Side.SELL);

        // Aggregate fields are kept for compatibility; the per-side fields are
        // the ones used by the expanded CSV export.
        double commission = buyerCommission + sellerCommission;
        double stampTax = sellerStampTax;
        double transferFee = buyerTransferFee + sellerTransferFee;

        Trade trade = new Trade(
                nextTradeId++, nextSequence++, incoming.getSymbol(),
                tradePrice, quantity,
                buyOrder.getTraderId(), sellOrder.getTraderId(),
                buyOrder.getId(), sellOrder.getId(),
                commission, stampTax, transferFee,
                buyerCommission, sellerCommission,
                buyerTransferFee, sellerTransferFee,
                sellerStampTax,
                LocalDateTime.now());

        trades.add(trade);
        tickVolume.merge(trade.getSymbol(), (long) trade.getQuantity(), Long::sum);
        lastPrices.put(incoming.getSymbol(), tradePrice);
        executed.add(trade);
    }

    private static boolean canMatch(Order incoming, Order resting) {
        return incoming.getSide() == Side.BUY
                ? incoming.getPrice() + EPSILON >= resting.getPrice()
                : incoming.getPrice() - EPSILON <= resting.getPrice();
    }

    /**
     * Releases the frozen cash/shares of the unfilled part of an order.
     */
    private void releaseReservation(Order order) {
        if (order.getRemainingQuantity() <= 0) {
            return;
        }
        Account account = requireAccount(order.getTraderId());
        if (order.getSide() == Side.BUY) {
            account.releaseCash(order.getPrice() * order.getRemainingQuantity()
                    * feeSchedule.buyerReservationFactor());
        } else {
            account.releaseShares(order.getSymbol(), order.getRemainingQuantity());
        }
    }

    // ------------------------------------------------------------------
    // Queries (all return safe copies or immutable views)
    // ------------------------------------------------------------------

    public List<String> getSymbols() {
        lock.lock();
        try {
            return List.copyOf(books.keySet());
        } finally {
            lock.unlock();
        }
    }

    public boolean hasSymbol(String symbol) {
        lock.lock();
        try {
            return books.containsKey(symbol);
        } finally {
            lock.unlock();
        }
    }

    public double getLastPrice(String symbol) {
        lock.lock();
        try {
            Double price = lastPrices.get(symbol);
            if (price == null) {
                throw new TradingException(TradingException.Reason.UNKNOWN_SYMBOL,
                        "Unknown symbol: " + symbol);
            }
            return price;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return the previous close used to compute today's price band
     */
    public double getPreClosePrice(String symbol) {
        lock.lock();
        try {
            Double price = preClosePrices.get(symbol);
            if (price == null) {
                throw new TradingException(TradingException.Reason.UNKNOWN_SYMBOL,
                        "Unknown symbol: " + symbol);
            }
            return price;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return today's price band of one stock
     */
    public PriceBand getPriceBand(String symbol) {
        lock.lock();
        try {
            return buildPriceBand(symbol);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable copy of all price bands, in configuration order
     */
    public Map<String, PriceBand> getPriceBands() {
        lock.lock();
        try {
            Map<String, PriceBand> bands = new LinkedHashMap<>();
            for (String symbol : books.keySet()) {
                bands.put(symbol, buildPriceBand(symbol));
            }
            return Collections.unmodifiableMap(bands);
        } finally {
            lock.unlock();
        }
    }

    public Set<String> getStSymbols() {
        return stSymbols;
    }

    public FeeSchedule getFeeSchedule() {
        return feeSchedule;
    }

    /**
     * @return immutable copy of last prices, in configuration order
     */
    public Map<String, Double> getLastPrices() {
        lock.lock();
        try {
            return Collections.unmodifiableMap(new LinkedHashMap<>(lastPrices));
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return the live account, or {@code null} when unknown. All account
     *         methods are synchronized, so reading it is safe.
     */
    public Account getAccount(String traderId) {
        lock.lock();
        try {
            return accounts.get(traderId);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable copy of the accounts, in registration order
     */
    public List<Account> getAccounts() {
        lock.lock();
        try {
            return List.copyOf(accounts.values());
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable copy of the executed trades
     */
    public List<Trade> getTrades() {
        lock.lock();
        try {
            return List.copyOf(trades);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable copy of realized sell records, in execution order
     */
    public List<ClosedTrade> getClosedTrades() {
        lock.lock();
        try {
            return List.copyOf(closedTrades);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Clears the per-run trade and realized-P&amp;L history.
     *
     * <p>Accounts, resting orders and price state are intentionally kept: a new
     * simulation run continues from the current portfolio but must not mix its
     * metrics with the previous run. Called by {@link com.trading.simulation.SimulationRunner}
     * at construction and at the start of every run.</p>
     */
    public void resetHistory() {
        lock.lock();
        try {
            trades.clear();
            closedTrades.clear();
            tickVolume.clear();
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return realized sell records for one agent, in execution order
     */
    public List<ClosedTrade> getClosedTrades(String agentId) {
        lock.lock();
        try {
            List<ClosedTrade> result = new ArrayList<>();
            for (ClosedTrade closedTrade : closedTrades) {
                if (closedTrade.getAgentId().equals(agentId)) {
                    result.add(closedTrade);
                }
            }
            return List.copyOf(result);
        } finally {
            lock.unlock();
        }
    }

    public int getTradeCount() {
        lock.lock();
        try {
            return trades.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Clears the per-symbol volume counter for the next simulation tick.
     *
     * <p>Called by the runner at the start of a tick; it does not touch the
     * order book or any matching rule.</p>
     */
    public void resetTickVolume() {
        lock.lock();
        try {
            tickVolume.clear();
        } finally {
            lock.unlock();
        }
    }

    /**
     * @param symbol traded symbol
     * @return shares executed in the current tick
     */
    public long getTickVolume(String symbol) {
        lock.lock();
        try {
            return tickVolume.getOrDefault(symbol, 0L);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable snapshot of the current tick's volume per symbol
     */
    public Map<String, Long> getTickVolumes() {
        lock.lock();
        try {
            return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(tickVolume));
        } finally {
            lock.unlock();
        }
    }

    /**
     * @param fromIndex trade count already seen by the caller
     * @return immutable list of the trades executed after that point
     */
    public List<Trade> getTradesSince(int fromIndex) {
        lock.lock();
        try {
            if (fromIndex < 0 || fromIndex > trades.size()) {
                throw new IllegalArgumentException("Invalid trade index: " + fromIndex);
            }
            return List.copyOf(trades.subList(fromIndex, trades.size()));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the latest executions in which the trader participated.
     *
     * <p>Used only when an LLM agent builds its prompt, so the scan is rare.
     * The loop walks the history backwards and stops after {@code limit} hits,
     * which keeps the cost proportional to the result size for an active
     * trader.</p>
     *
     * @param traderId buyer or seller id
     * @param limit    maximum number of trades, at least 1
     * @return immutable list, newest last
     */
    public List<Trade> getRecentTradesFor(String traderId, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1: " + limit);
        }
        lock.lock();
        try {
            List<Trade> result = new ArrayList<>(Math.min(limit, 16));
            for (int i = trades.size() - 1; i >= 0 && result.size() < limit; i--) {
                Trade trade = trades.get(i);
                if (traderId.equals(trade.getBuyerId()) || traderId.equals(trade.getSellerId())) {
                    result.add(trade);
                }
            }
            java.util.Collections.reverse(result);
            return List.copyOf(result);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return total number of shares traded across all symbols
     */
    public long getTotalVolume() {
        lock.lock();
        try {
            long volume = 0;
            for (Trade trade : trades) {
                volume += trade.getQuantity();
            }
            return volume;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return total transaction costs paid by all participants
     */
    public double getTotalFees() {
        lock.lock();
        try {
            double fees = 0.0;
            for (Trade trade : trades) {
                fees += trade.getTotalFees();
            }
            return fees;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable snapshot of one book, with at most {@code levels}
     *         aggregated levels per side
     */
    public MarketDepth getMarketDepth(String symbol, int levels) {
        lock.lock();
        try {
            OrderBook book = requireBook(symbol);
            return new MarketDepth(symbol, lastPrices.get(symbol),
                    book.getDepth(Side.BUY, levels),
                    book.getDepth(Side.SELL, levels));
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return immutable copy of one side of a book, best order first
     */
    public List<Order> getOrders(String symbol, Side side, int limit) {
        lock.lock();
        try {
            return List.copyOf(requireBook(symbol).getOrders(side, limit));
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return the active orders of one trader, oldest first
     */
    public List<Order> getActiveOrders(String traderId) {
        lock.lock();
        try {
            List<Order> result = new ArrayList<>();
            for (Order order : activeOrders.values()) {
                if (order.getTraderId().equals(traderId)) {
                    result.add(order);
                }
            }
            result.sort((a, b) -> Long.compare(a.getSequence(), b.getSequence()));
            return List.copyOf(result);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return aggregate open interest of one side of a book
     */
    public int getOpenQuantity(String symbol, Side side) {
        lock.lock();
        try {
            return requireBook(symbol).getTotalQuantity(side);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return best bid/ask level of a symbol, or a snapshot with empty sides
     */
    public MarketDepth getBestQuote(String symbol) {
        return getMarketDepth(symbol, 1);
    }

    // ------------------------------------------------------------------
    // Listeners
    // ------------------------------------------------------------------

    public void addListener(MatchingEngineListener listener) {
        listeners.add(listener);
    }

    public void removeListener(MatchingEngineListener listener) {
        listeners.remove(listener);
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private void notifyAccepted(Order order) {
        for (MatchingEngineListener listener : listeners) {
            listener.onOrderAccepted(order);
        }
    }

    private void notifyRejected(OrderRejection rejection) {
        for (MatchingEngineListener listener : listeners) {
            listener.onOrderRejected(rejection);
        }
    }

    private void notifyTrades(List<Trade> executedTrades) {
        for (Trade trade : executedTrades) {
            for (MatchingEngineListener listener : listeners) {
                listener.onTrade(trade);
            }
            for (MatchingEngineListener listener : listeners) {
                listener.onPriceChanged(trade.getSymbol(), trade.getPrice());
            }
        }
    }

    private Account requireAccount(String traderId) {
        Account account = accounts.get(traderId);
        if (account == null) {
            throw new TradingException(TradingException.Reason.UNKNOWN_TRADER,
                    "Unknown trader: " + traderId);
        }
        return account;
    }

    private OrderBook requireBook(String symbol) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            throw new TradingException(TradingException.Reason.UNKNOWN_SYMBOL,
                    "Unknown symbol: " + symbol);
        }
        return book;
    }

    private PriceBand buildPriceBand(String symbol) {
        requireBook(symbol);
        Double preClose = preClosePrices.get(symbol);
        return new PriceBand(symbol, preClose, stSymbols.contains(symbol));
    }

    private static void requireValidPrice(double price) {
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new TradingException(TradingException.Reason.INVALID_PRICE,
                    "Price must be positive and finite: " + price);
        }
        double cents = Math.rint(price * 100.0);
        if (Math.abs(price * 100.0 - cents) > 1e-6) {
            throw new TradingException(TradingException.Reason.INVALID_PRICE,
                    "Price must be a multiple of " + PRICE_TICK + ": " + price);
        }
    }

    private static void requirePositiveQuantity(int quantity) {
        if (quantity <= 0) {
            throw new TradingException(TradingException.Reason.INVALID_QUANTITY,
                    "Quantity must be positive: " + quantity);
        }
    }

    private static void requireBuyLot(int quantity) {
        if (quantity % TradingRules.BUY_LOT_SIZE != 0) {
            throw new TradingException(TradingException.Reason.INVALID_QUANTITY,
                    "Buy quantity must be a multiple of " + TradingRules.BUY_LOT_SIZE
                            + ": " + quantity);
        }
    }

    @Override
    public String toString() {
        lock.lock();
        try {
            return "MatchingEngine[symbols=" + books.keySet()
                    + ", accounts=" + accounts.size()
                    + ", trades=" + trades.size()
                    + ", fees=" + feeSchedule + ']';
        } finally {
            lock.unlock();
        }
    }
}
