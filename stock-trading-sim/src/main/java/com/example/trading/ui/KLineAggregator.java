package com.example.trading.ui;

import com.example.trading.engine.MarketListener;
import com.example.trading.model.Candle;
import com.example.trading.model.Order;
import com.example.trading.model.Trade;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.*;

/**
 * 成交 → K 线聚合器。
 */
public class KLineAggregator implements MarketListener {

    private final long bucketMs;
    private final int maxCandles;
    private final Map<String, Deque<Candle>> series = new HashMap<>();
    private final Map<String, Long> lastBucket = new HashMap<>();

    public final ObservableList<Candle> candles = FXCollections.observableArrayList();

    private String currentSymbol = "AAPL";
    private MarketListener downstream;

    public KLineAggregator(long bucketMs, int maxCandles) {
        this.bucketMs = bucketMs;
        this.maxCandles = maxCandles;
    }

    public void setDownstream(MarketListener downstream) { this.downstream = downstream; }

    public void setCurrentSymbol(String symbol) {
        this.currentSymbol = symbol;
        Platform.runLater(() -> candles.setAll(snapshot(symbol)));
    }

    @Override
    public void onTrade(Trade t) {
        long bucket = (t.timestamp / bucketMs) * bucketMs;
        synchronized (series) {
            Deque<Candle> dq = series.computeIfAbsent(t.symbol, k -> new ArrayDeque<>());
            Long last = lastBucket.get(t.symbol);
            if (last == null || bucket > last) {
                dq.addLast(new Candle(bucket, t.price, t.price, t.price, t.price, t.quantity));
                lastBucket.put(t.symbol, bucket);
                while (dq.size() > maxCandles) dq.removeFirst();
            } else {
                Candle c = dq.removeLast();
                dq.addLast(c.merge(t.price, t.quantity));
            }
        }
        if (t.symbol.equals(currentSymbol)) {
            List<Candle> snap = snapshot(currentSymbol);
            Platform.runLater(() -> candles.setAll(snap));
        }
        if (downstream != null) downstream.onTrade(t);
    }

    @Override public void onReject(String traderId, String reason) {
        if (downstream != null) downstream.onReject(traderId, reason);
    }

    @Override public void onOrderExpired(Order order) {
        if (downstream != null) downstream.onOrderExpired(order);
    }

    private List<Candle> snapshot(String symbol) {
        synchronized (series) {
            Deque<Candle> dq = series.get(symbol);
            if (dq == null) return List.of();
            List<Candle> list = new ArrayList<>(dq);
            list.sort(Comparator.comparingLong(c -> c.bucketStartMs));
            return list;
        }
    }
}
