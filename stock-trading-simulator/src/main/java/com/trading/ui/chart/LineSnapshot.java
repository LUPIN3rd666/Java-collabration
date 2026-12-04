package com.trading.ui.chart;

import java.util.Collections;
import java.util.List;

/**
 * Immutable equity-curve snapshot for one trader and one period.
 */
public final class LineSnapshot {

    private final ChartPeriod period;
    private final List<TickPoint> points;
    private final double minValue;
    private final double maxValue;
    private final int firstTick;
    private final int lastTick;
    private final double lastValue;

    public LineSnapshot(ChartPeriod period, List<TickPoint> points,
                        double minValue, double maxValue,
                        int firstTick, int lastTick, double lastValue) {
        this.period = period;
        this.points = Collections.unmodifiableList(points);
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.firstTick = firstTick;
        this.lastTick = lastTick;
        this.lastValue = lastValue;
    }

    public static LineSnapshot empty(ChartPeriod period) {
        return new LineSnapshot(period, List.of(), 0.0, 0.0, 0, 0, 0.0);
    }

    public ChartPeriod getPeriod() {
        return period;
    }

    public List<TickPoint> getPoints() {
        return points;
    }

    public double getMinValue() {
        return minValue;
    }

    public double getMaxValue() {
        return maxValue;
    }

    public int getFirstTick() {
        return firstTick;
    }

    public int getLastTick() {
        return lastTick;
    }

    public double getLastValue() {
        return lastValue;
    }

    public boolean isEmpty() {
        return points.isEmpty();
    }
}
