package com.example.trading.model;

import java.util.*;

/**
 * 订单簿。
 */
public class OrderBook {
    public final String symbol;

    public final PriorityQueue<Order> bids = new PriorityQueue<>((a, b) -> {
        int c = Double.compare(b.price, a.price);
        return c != 0 ? c : Long.compare(a.timestamp, b.timestamp);
    });

    public final PriorityQueue<Order> asks = new PriorityQueue<>((a, b) -> {
        int c = Double.compare(a.price, b.price);
        return c != 0 ? c : Long.compare(a.timestamp, b.timestamp);
    });

    public OrderBook(String symbol) { this.symbol = symbol; }

    public synchronized void add(Order o) {
        if (o.side == Side.BUY) bids.offer(o);
        else asks.offer(o);
    }

    public synchronized Order peekBestBid() { return bids.peek(); }
    public synchronized Order peekBestAsk() { return asks.peek(); }
    public synchronized Order pollBestBid() { return bids.poll(); }
    public synchronized Order pollBestAsk() { return asks.poll(); }

    public synchronized void removeFilled() {
        bids.removeIf(Order::isFilled);
        asks.removeIf(Order::isFilled);
    }

    public synchronized List<Order> removeExpired(long nowMs) {
        List<Order> removed = new ArrayList<>();
        Iterator<Order> itB = bids.iterator();
        while (itB.hasNext()) {
            Order o = itB.next();
            if (o.isExpired(nowMs)) { itB.remove(); removed.add(o); }
        }
        Iterator<Order> itA = asks.iterator();
        while (itA.hasNext()) {
            Order o = itA.next();
            if (o.isExpired(nowMs)) { itA.remove(); removed.add(o); }
        }
        return removed;
    }

    public synchronized List<Order> topBids(int n) {
        List<Order> l = new ArrayList<>(bids);
        l.sort(bids.comparator());
        return l.subList(0, Math.min(n, l.size()));
    }

    public synchronized List<Order> topAsks(int n) {
        List<Order> l = new ArrayList<>(asks);
        l.sort(asks.comparator());
        return l.subList(0, Math.min(n, l.size()));
    }
}