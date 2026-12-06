package com.trading.ui.chart;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Pure-Java OHLC aggregation for one symbol and one period.
 *
 * <p>Responsibilities:</p>
 * <ul>
 *   <li>turn tick prices into OHLC bars for the selected period;</li>
 *   <li>keep only the most recent {@value #MAX_BARS} bars and
 *       {@value #MAX_LINE_POINTS} line points (the sliding window);</li>
 *   <li>compute the y-axis extremes and the maximum volume.</li>
 * </ul>
 *
 * <p>The class has no JavaFX imports and no I/O. It is driven by the simulation
 * thread and published through {@link #snapshot()}; the Canvas renderer never
 * trims data.</p>
 */
public final class PriceChartDataModel {

    /** Hard sliding-window limit for bars. */
    public static final int MAX_BARS = 200;

    /** Hard sliding-window limit for line-mode points. */
    public static final int MAX_LINE_POINTS = 200;

    private final ChartPeriod period;
    private final ChartClock clock;

    private final Deque<Candle> completedBars = new ArrayDeque<>();
    private final Deque<TickPoint> linePoints = new ArrayDeque<>();

    private CandleBuilder current;

    public PriceChartDataModel(ChartPeriod period, ChartClock clock) {
        this.period = period;
        this.clock = clock;
    }

    /**
     * Applies one simulation tick.
     *
     * @param tick   1-based tick
     * @param price  last traded price
     * @param volume shares traded during this tick
     */
    public void onTick(int tick, double price, long volume) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!(price > 0) || !Double.isFinite(price)) {
            throw new IllegalArgumentException("price must be positive: " + price);
        }
        if (volume < 0) {
            throw new IllegalArgumentException("volume must be >= 0: " + volume);
        }

        LocalDateTime time = clock.timeAt(tick);
        linePoints.addLast(new TickPoint(tick, time, price, volume));
        while (linePoints.size() > MAX_LINE_POINTS) {
            linePoints.removeFirst();
        }

        int ticksPerBar = clock.ticksPerBar(period);
        int startTick = ((tick - 1) / ticksPerBar) * ticksPerBar + 1;

        if (current == null || current.startTick != startTick) {
            if (current != null) {
                completedBars.addLast(current.build());
                while (completedBars.size() > MAX_BARS) {
                    completedBars.removeFirst();
                }
            }
            current = new CandleBuilder(startTick, time, price, volume);
        } else {
            current.add(price, volume, tick);
        }
    }

    /**
     * @return immutable copy of the current window; safe to hand to the UI
     */
    public ChartSnapshot snapshot() {
        List<Candle> bars = new ArrayList<>(completedBars.size() + 1);
        bars.addAll(completedBars);
        if (current != null) {
            bars.add(current.build());
        }
        while (bars.size() > MAX_BARS) {
            bars.remove(0);
        }

        if (bars.isEmpty()) {
            return ChartSnapshot.empty(period);
        }

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        long maxVolume = 0;
        for (Candle bar : bars) {
            min = Math.min(min, bar.getLow());
            max = Math.max(max, bar.getHigh());
            maxVolume = Math.max(maxVolume, bar.getVolume());
        }

        List<TickPoint> line = new ArrayList<>();
        if (period == ChartPeriod.TICK) {
            line.addAll(linePoints);
        } else {
            for (Candle bar : bars) {
                line.add(new TickPoint(bar.getEndTick(), bar.getTime(),
                        bar.getClose(), bar.getVolume()));
            }
        }
        while (line.size() > MAX_LINE_POINTS) {
            line.remove(0);
        }

        Candle last = bars.get(bars.size() - 1);
        List<Double> closes = new ArrayList<>(bars.size());
        for (Candle bar : bars) {
            closes.add(bar.getClose());
        }
        IndicatorSeries indicators = IndicatorCalculator.compute(closes);
        return new ChartSnapshot(period, bars, line, min, max, maxVolume,
                bars.get(0).getStartTick(), last.getEndTick(), last.getClose(), indicators);
    }

    public ChartPeriod getPeriod() {
        return period;
    }

    public boolean isEmpty() {
        return current == null && completedBars.isEmpty();
    }

    public void reset() {
        completedBars.clear();
        linePoints.clear();
        current = null;
    }

    /**
     * Mutable accumulator; never leaves the model.
     */
    private static final class CandleBuilder {

        private final int startTick;
        private final LocalDateTime time;
        private final double open;
        private double high;
        private double low;
        private double close;
        private long volume;
        private int endTick;

        private CandleBuilder(int startTick, LocalDateTime time,
                              double open, long volume) {
            this.startTick = startTick;
            this.time = time;
            this.open = open;
            this.high = open;
            this.low = open;
            this.close = open;
            this.volume = volume;
            this.endTick = startTick;
        }

        private void add(double price, long tickVolume, int tick) {
            high = Math.max(high, price);
            low = Math.min(low, price);
            close = price;
            volume += tickVolume;
            endTick = tick;
        }

        private Candle build() {
            return new Candle(startTick, endTick, time, open, high, low, close, volume);
        }
    }
}
