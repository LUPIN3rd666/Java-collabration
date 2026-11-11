package com.example.trading.engine;

import com.example.trading.model.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 撮合引擎。
 */
public class MatchingEngine {
    private final Map<String, OrderBook> books = new ConcurrentHashMap<>();
    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Map<String, Double> lastPrices = new ConcurrentHashMap<>();
    private final List<Trade> trades = Collections.synchronizedList(new ArrayList<>());
    private final ReentrantLock engineLock = new ReentrantLock();
    private final MarketListener listener;

    private final Thread expiryThread;
    private volatile boolean expiryRunning = true;
    private static final long EXPIRY_SCAN_INTERVAL_MS = 2_000;

    public MatchingEngine(Map<String, Double> initialPrices, MarketListener listener) {
        this.listener = listener;
        for (Map.Entry<String, Double> e : initialPrices.entrySet()) {
            books.put(e.getKey(), new OrderBook(e.getKey()));
            lastPrices.put(e.getKey(), e.getValue());
        }
        this.expiryThread = new Thread(this::expiryLoop, "order-expiry-cleaner");
        this.expiryThread.setDaemon(true);
        this.expiryThread.start();
    }

    private void expiryLoop() {
        while (expiryRunning) {
            try {
                Thread.sleep(EXPIRY_SCAN_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            try { sweepExpired(); } catch (Exception e) {
                System.err.println("[expiry] error: " + e.getMessage());
            }
        }
    }

    private void sweepExpired() {
        long now = System.currentTimeMillis();
        List<Order> expired = new ArrayList<>();
        engineLock.lock();
        try {
            for (OrderBook book : books.values())
                expired.addAll(book.removeExpired(now));
        } finally {
            engineLock.unlock();
        }
        if (listener != null)
            for (Order o : expired) listener.onOrderExpired(o);
    }

    public void shutdown() {
        expiryRunning = false;
        expiryThread.interrupt();
    }

    public void registerAccount(Account acc) { accounts.put(acc.traderId, acc); }
    public Account getAccount(String id) { return accounts.get(id); }
    public double getLastPrice(String sym) { return lastPrices.getOrDefault(sym, 0.0); }
    public Map<String, Double> getLastPrices() { return new HashMap<>(lastPrices); }
    public Map<String, Account> getAccounts() { return accounts; }
    public List<Trade> getTrades() { return new ArrayList<>(trades); }
    public Collection<String> getSymbols() { return books.keySet(); }
    public OrderBook getBook(String sym) { return books.get(sym); }

    public boolean submitOrder(Order order) {
        engineLock.lock();
        try {
            Account acc = accounts.get(order.traderId);
            if (acc == null) return false;
            if (!acc.isActive()) {
                if (listener != null) listener.onReject(order.traderId, "account inactive");
                return false;
            }
            OrderBook book = books.get(order.symbol);
            if (book == null) return false;

            if (order.side == Side.BUY) {
                if (!acc.hasCash(order.price * order.getRemaining())) {
                    if (listener != null) listener.onReject(order.traderId, "insufficient cash");
                    return false;
                }
            } else {
                if (!acc.hasShares(order.symbol, order.getRemaining())) {
                    if (listener != null) listener.onReject(order.traderId, "insufficient shares");
                    return false;
                }
            }

            match(order, book, acc);
            if (!order.isFilled()) book.add(order);
            book.removeFilled();
            return true;
        } finally {
            engineLock.unlock();
        }
    }

    private void match(Order incoming, OrderBook book, Account inAcc) {
        while (!incoming.isFilled()) {
            Order best = incoming.side == Side.BUY ? book.peekBestAsk() : book.peekBestBid();
            if (best == null) break;

            boolean canMatch = incoming.side == Side.BUY
                    ? incoming.price >= best.price
                    : incoming.price <= best.price;
            if (!canMatch) break;
            if (incoming.traderId.equals(best.traderId)) break;

            int qty = Math.min(incoming.getRemaining(), best.getRemaining());
            double tradePrice = best.price;

            Account buyer  = incoming.side == Side.BUY ? inAcc : accounts.get(best.traderId);
            Account seller = incoming.side == Side.SELL ? inAcc : accounts.get(best.traderId);

            if (!buyer.hasCash(tradePrice * qty)
                    || !seller.hasShares(incoming.symbol, qty)) break;

            buyer.debit(tradePrice * qty);
            buyer.addShares(incoming.symbol, qty);
            seller.credit(tradePrice * qty);
            seller.removeShares(incoming.symbol, qty);

            incoming.reduce(qty);
            best.reduce(qty);

            if (best.isFilled()) {
                if (incoming.side == Side.BUY) book.pollBestAsk();
                else book.pollBestBid();
            }

            lastPrices.put(incoming.symbol, tradePrice);
            Trade t = new Trade(incoming.symbol, tradePrice, qty, buyer.traderId, seller.traderId);
            trades.add(t);
            if (listener != null) listener.onTrade(t);
        }
    }
}
