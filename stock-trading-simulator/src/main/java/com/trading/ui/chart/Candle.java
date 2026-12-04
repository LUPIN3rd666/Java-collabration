package com.trading.ui.chart;

import java.time.LocalDateTime;

/**
 * One OHLC bar. Immutable; built by {@link PriceChartDataModel}.
 */
public final class Candle {

    private final int startTick;
    private final int endTick;
    private final LocalDateTime time;
    private final double open;
    private final double high;
    private final double low;
    private final double close;
    private final long volume;

    public Candle(int startTick, int endTick, LocalDateTime time,
                  double open, double high, double low, double close, long volume) {
        if (startTick < 1 || endTick < startTick) {
            throw new IllegalArgumentException("invalid candle ticks: "
                    + startTick + ".." + endTick);
        }
        if (!(high >= low) || !(open >= low) || !(open <= high)
                || !(close >= low) || !(close <= high)) {
            throw new IllegalArgumentException("invalid OHLC: "
                    + open + "/" + high + "/" + low + "/" + close);
        }
        if (volume < 0) {
            throw new IllegalArgumentException("volume must be >= 0: " + volume);
        }
        this.startTick = startTick;
        this.endTick = endTick;
        this.time = time;
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.volume = volume;
    }

    public int getStartTick() {
        return startTick;
    }

    public int getEndTick() {
        return endTick;
    }

    public LocalDateTime getTime() {
        return time;
    }

    public double getOpen() {
        return open;
    }

    public double getHigh() {
        return high;
    }

    public double getLow() {
        return low;
    }

    public double getClose() {
        return close;
    }

    public long getVolume() {
        return volume;
    }

    public boolean isBullish() {
        return close >= open;
    }
}
