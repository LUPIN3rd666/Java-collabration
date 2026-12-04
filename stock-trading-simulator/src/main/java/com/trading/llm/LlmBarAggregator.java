package com.trading.llm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Aggregates the simulation tick stream into 5-minute and 15-minute OHLC bars.
 *
 * <p>The simulation clock is the single time axis: one tick equals one simulated
 * minute, matching the chart presentation. The aggregator is fed once per
 * decision tick and keeps only a bounded number of bars, so prompt size and
 * memory stay flat for long runs.</p>
 *
 * <p>This class is owned by one LLM strategy and is only called from the
 * runner thread; methods are synchronized so a reset from another thread is
 * also safe.</p>
 */
public final class LlmBarAggregator {

    /** 5-minute bar period in ticks. */
    public static final int PERIOD_5M = 5;

    /** 15-minute bar period in ticks. */
    public static final int PERIOD_15M = 15;

    private static final int MAX_CLOSED_BARS = 30;
    private static final int MAX_TICK_CLOSES = 40;

    private static final class Series {
        private final Map<Integer, Deque<LlmBar>> closed = new HashMap<>();
        private final Map<Integer, LlmBarState> current = new HashMap<>();
        private final Deque<Double> tickCloses = new ArrayDeque<>();

        private Series() {
            closed.put(PERIOD_5M, new ArrayDeque<>());
            closed.put(PERIOD_15M, new ArrayDeque<>());
        }
    }

    private static final class LlmBarState {
        private final int startTick;
        private final int index;
        private double open;
        private double high;
        private double low;
        private double close;
        private long volume;

        private LlmBarState(int startTick, int index, double price, long volume) {
            this.startTick = startTick;
            this.index = index;
            this.open = price;
            this.high = price;
            this.low = price;
            this.close = price;
            this.volume = Math.max(0L, volume);
        }

        private void update(double price, long tickVolume) {
            high = Math.max(high, price);
            low = Math.min(low, price);
            close = price;
            volume += Math.max(0L, tickVolume);
        }
    }

    private final Map<String, Series> seriesBySymbol = new HashMap<>();
    private int lastTick;

    /**
     * Applies one simulation tick without volume information.
     */
    public synchronized void update(int tick, Map<String, Double> prices) {
        update(tick, prices, Map.of());
    }

    /**
     * Applies one simulation tick together with the per-symbol volume.
     *
     * @param tick    1-based simulation tick
     * @param prices  last price per symbol
     * @param volumes shares executed in this tick per symbol
     */
    public synchronized void update(int tick, Map<String, Double> prices,
                                    Map<String, Long> volumes) {
        if (tick <= lastTick || prices == null || prices.isEmpty()) {
            return;
        }
        lastTick = tick;

        for (Map.Entry<String, Double> entry : new TreeMap<>(prices).entrySet()) {
            double price = entry.getValue();
            if (!(price > 0)) {
                continue;
            }
            long volume = volumes == null ? 0L
                    : volumes.getOrDefault(entry.getKey(), 0L);
            Series series = seriesBySymbol.computeIfAbsent(entry.getKey(), key -> new Series());
            series.tickCloses.addLast(price);
            while (series.tickCloses.size() > MAX_TICK_CLOSES) {
                series.tickCloses.removeFirst();
            }
            for (int period : new int[]{PERIOD_5M, PERIOD_15M}) {
                updateBar(series, period, tick, price, volume);
            }
        }
    }

    private void updateBar(Series series, int period, int tick, double price, long volume) {
        int index = (tick - 1) / period;
        LlmBarState current = series.current.get(period);
        if (current == null || current.index != index) {
            current = new LlmBarState(tick, index, price, volume);
            series.current.put(period, current);
        } else {
            current.update(price, volume);
        }

        if (tick % period == 0) {
            Deque<LlmBar> closed = series.closed.get(period);
            closed.addLast(new LlmBar(current.startTick, current.open, current.high,
                    current.low, current.close, current.volume));
            while (closed.size() > MAX_CLOSED_BARS) {
                closed.removeFirst();
            }
            series.current.remove(period);
        }
    }

    /**
     * @return whether a bar of that period closed exactly at this tick
     */
    public static boolean isBarClose(int period, int tick) {
        return tick > 0 && tick % period == 0;
    }

    /**
     * @return at most {@code max} most recent closed bars, oldest first
     */
    public synchronized List<LlmBar> bars(String symbol, int period, int max) {
        Series series = seriesBySymbol.get(symbol);
        if (series == null || max <= 0) {
            return List.of();
        }
        Deque<LlmBar> closed = series.closed.get(period);
        if (closed == null || closed.isEmpty()) {
            return List.of();
        }
        List<LlmBar> all = new ArrayList<>(closed);
        int from = Math.max(0, all.size() - max);
        return List.copyOf(all.subList(from, all.size()));
    }

    /**
     * @return simple moving average of the last {@code window} tick closes, or
     *         {@link Double#NaN} when there is not enough history
     */
    public synchronized double movingAverage(String symbol, int window) {
        Series series = seriesBySymbol.get(symbol);
        if (series == null || window <= 0 || series.tickCloses.size() < window) {
            return Double.NaN;
        }
        double sum = 0.0;
        int skip = series.tickCloses.size() - window;
        int index = 0;
        for (double value : series.tickCloses) {
            if (index++ < skip) {
                continue;
            }
            sum += value;
        }
        return sum / window;
    }

    public synchronized void reset() {
        seriesBySymbol.clear();
        lastTick = 0;
    }
}
