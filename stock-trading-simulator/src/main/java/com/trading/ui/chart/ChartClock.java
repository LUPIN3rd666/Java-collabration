package com.trading.ui.chart;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Maps a simulation tick to a display timestamp.
 *
 * <p><strong>This is a presentation clock only.</strong> The backend's
 * {@code simulation.ticks.per.day} still drives T+1, pre-close and day
 * rollover. The chart clock exists so labels such as {@code 09:30} and periods
 * such as {@code 5min} are meaningful, without changing any market rule.</p>
 */
public final class ChartClock {

    private static final LocalDateTime DEFAULT_BASE =
            LocalDateTime.of(2026, 1, 1, 9, 30);

    private final LocalDateTime base;
    private final int tickMinutes;
    private final int ticksPerDay;

    public ChartClock(LocalDateTime base, int tickMinutes, int ticksPerDay) {
        this.base = Objects.requireNonNull(base, "base");
        if (tickMinutes < 1) {
            throw new IllegalArgumentException("tickMinutes must be >= 1: " + tickMinutes);
        }
        if (ticksPerDay < 1) {
            throw new IllegalArgumentException("ticksPerDay must be >= 1: " + ticksPerDay);
        }
        this.tickMinutes = tickMinutes;
        this.ticksPerDay = ticksPerDay;
    }

    public static ChartClock defaultClock(int tickMinutes, int ticksPerDay) {
        return new ChartClock(DEFAULT_BASE, tickMinutes, ticksPerDay);
    }

    /**
     * @param tick 1-based simulation tick
     * @return display timestamp of that tick
     */
    public LocalDateTime timeAt(int tick) {
        if (tick < 1) {
            throw new IllegalArgumentException("tick must be >= 1: " + tick);
        }
        return base.plusMinutes((long) (tick - 1) * tickMinutes);
    }

    public int ticksPerBar(ChartPeriod period) {
        return period.ticksPerBar(tickMinutes);
    }

    /**
     * @return whether the backend closes a trading day at this tick
     */
    public boolean isDayBoundary(int tick) {
        return tick > 0 && tick % ticksPerDay == 0;
    }

    public LocalDateTime getBase() {
        return base;
    }

    public int getTickMinutes() {
        return tickMinutes;
    }

    public int getTicksPerDay() {
        return ticksPerDay;
    }
}
