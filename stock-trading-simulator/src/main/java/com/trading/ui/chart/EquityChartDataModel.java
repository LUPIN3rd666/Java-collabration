package com.trading.ui.chart;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Pure-Java equity curve aggregation, one trader and one period.
 *
 * <p>Equity is sampled once per tick by the backend
 * ({@code Agent.recordEquity}); this model keeps the last value of each bar so
 * the curve shares the price chart's x-axis. Sliding window: 200 points.</p>
 */
public final class EquityChartDataModel {

    public static final int MAX_POINTS = 200;

    private final ChartPeriod period;
    private final ChartClock clock;

    private final Deque<TickPoint> completed = new ArrayDeque<>();

    private int currentStartTick;
    private int currentEndTick;
    private double currentValue;
    private boolean hasCurrent;

    public EquityChartDataModel(ChartPeriod period, ChartClock clock) {
        this.period = period;
        this.clock = clock;
    }

    /**
     * Applies the end-of-tick equity of one trader.
     */
    public void onEquity(int tick, double equity) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        if (!Double.isFinite(equity)) {
            throw new IllegalArgumentException("equity must be finite: " + equity);
        }

        int ticksPerBar = clock.ticksPerBar(period);
        int startTick = ((tick - 1) / ticksPerBar) * ticksPerBar + 1;
        int endTick = startTick + ticksPerBar - 1;

        if (hasCurrent && currentStartTick != startTick) {
            completed.addLast(new TickPoint(currentEndTick,
                    clock.timeAt(currentEndTick), currentValue, 0));
            while (completed.size() > MAX_POINTS) {
                completed.removeFirst();
            }
            hasCurrent = false;
        }

        if (!hasCurrent) {
            currentStartTick = startTick;
            currentEndTick = endTick;
            hasCurrent = true;
        }
        currentValue = equity;
    }

    /**
     * @return immutable snapshot; the last bar is included as the live point
     */
    public LineSnapshot snapshot() {
        if (!hasCurrent && completed.isEmpty()) {
            return LineSnapshot.empty(period);
        }

        List<TickPoint> points = new ArrayList<>(completed.size() + 1);
        points.addAll(completed);
        if (hasCurrent) {
            points.add(new TickPoint(currentEndTick, clock.timeAt(currentEndTick),
                    currentValue, 0));
        }
        while (points.size() > MAX_POINTS) {
            points.remove(0);
        }

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (TickPoint point : points) {
            min = Math.min(min, point.getPrice());
            max = Math.max(max, point.getPrice());
        }

        return new LineSnapshot(period, points, min, max,
                points.get(0).getTick(), points.get(points.size() - 1).getTick(),
                points.get(points.size() - 1).getPrice());
    }

    public ChartPeriod getPeriod() {
        return period;
    }

    public boolean isEmpty() {
        return !hasCurrent && completed.isEmpty();
    }

    public void reset() {
        completed.clear();
        hasCurrent = false;
        currentValue = 0.0;
    }
}
