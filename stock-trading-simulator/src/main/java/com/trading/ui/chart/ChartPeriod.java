package com.trading.ui.chart;

import java.util.Locale;

/**
 * Chart time frame.
 *
 * <p>The simulation clock is tick-based; the chart maps it to a display time
 * (see {@link ChartClock}). {@link #TICK} keeps one point per simulation tick,
 * the other periods aggregate ticks into OHLC bars.</p>
 */
public enum ChartPeriod {

    TICK("Tick", 0),
    MINUTE_1("1min", 1),
    MINUTE_5("5min", 5),
    MINUTE_15("15min", 15),
    HOUR_1("1H", 60);

    private final String label;
    private final int minutes;

    ChartPeriod(String label, int minutes) {
        this.label = label;
        this.minutes = minutes;
    }

    public String getLabel() {
        return label;
    }

    public int getMinutes() {
        return minutes;
    }

    /**
     * @param tickMinutes simulated minutes per tick
     * @return number of ticks in one bar; at least 1
     */
    public int ticksPerBar(int tickMinutes) {
        if (this == TICK) {
            return 1;
        }
        return Math.max(1, minutes / Math.max(1, tickMinutes));
    }

    /**
     * @param tickMinutes simulated minutes per tick
     * @return whether this period has at least one tick of resolution
     */
    public boolean isAvailable(int tickMinutes) {
        return this == TICK || minutes >= Math.max(1, tickMinutes);
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s", label);
    }
}
