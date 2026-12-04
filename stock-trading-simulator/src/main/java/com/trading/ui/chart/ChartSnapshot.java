package com.trading.ui.chart;

import java.util.Collections;
import java.util.List;

/**
 * Immutable snapshot handed from the aggregation thread to the renderer.
 *
 * <p>The data model has already applied its sliding-window limit; the renderer
 * must never trim this list.</p>
 */
public final class ChartSnapshot {

    private final ChartPeriod period;
    private final List<Candle> bars;
    private final List<TickPoint> linePoints;
    private final double minPrice;
    private final double maxPrice;
    private final long maxVolume;
    private final int firstTick;
    private final int lastTick;
    private final double lastPrice;
    private final IndicatorSeries indicators;

    public ChartSnapshot(ChartPeriod period, List<Candle> bars, List<TickPoint> linePoints,
                         double minPrice, double maxPrice, long maxVolume,
                         int firstTick, int lastTick, double lastPrice) {
        this(period, bars, linePoints, minPrice, maxPrice, maxVolume,
                firstTick, lastTick, lastPrice, IndicatorSeries.empty());
    }

    public ChartSnapshot(ChartPeriod period, List<Candle> bars, List<TickPoint> linePoints,
                         double minPrice, double maxPrice, long maxVolume,
                         int firstTick, int lastTick, double lastPrice,
                         IndicatorSeries indicators) {
        this.period = period;
        this.bars = Collections.unmodifiableList(bars);
        this.linePoints = Collections.unmodifiableList(linePoints);
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.maxVolume = maxVolume;
        this.firstTick = firstTick;
        this.lastTick = lastTick;
        this.lastPrice = lastPrice;
        this.indicators = indicators == null ? IndicatorSeries.empty() : indicators;
    }

    public static ChartSnapshot empty(ChartPeriod period) {
        return new ChartSnapshot(period, List.of(), List.of(), 0.0, 0.0, 0,
                0, 0, 0.0);
    }

    public ChartPeriod getPeriod() {
        return period;
    }

    public List<Candle> getBars() {
        return bars;
    }

    /**
     * @return points for line mode: one per tick for {@link ChartPeriod#TICK},
     *         otherwise one close per aggregated bar
     */
    public List<TickPoint> getLinePoints() {
        return linePoints;
    }

    public double getMinPrice() {
        return minPrice;
    }

    public double getMaxPrice() {
        return maxPrice;
    }

    public long getMaxVolume() {
        return maxVolume;
    }

    public int getFirstTick() {
        return firstTick;
    }

    public int getLastTick() {
        return lastTick;
    }

    public double getLastPrice() {
        return lastPrice;
    }

    public IndicatorSeries getIndicators() {
        return indicators;
    }

    public boolean isEmpty() {
        return bars.isEmpty();
    }
}
