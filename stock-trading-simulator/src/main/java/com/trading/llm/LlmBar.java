package com.trading.llm;

import java.util.Locale;

/**
 * One closed OHLCV bar used in an LLM prompt.
 */
public final class LlmBar {

    private final int startTick;
    private final double open;
    private final double high;
    private final double low;
    private final double close;
    private final long volume;

    public LlmBar(int startTick, double open, double high, double low, double close) {
        this(startTick, open, high, low, close, 0L);
    }

    public LlmBar(int startTick, double open, double high, double low, double close,
                  long volume) {
        this.startTick = startTick;
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.volume = Math.max(0L, volume);
    }

    public int getStartTick() {
        return startTick;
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

    /**
     * @return shares executed inside this bar
     */
    public long getVolume() {
        return volume;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "t%d O%.2f H%.2f L%.2f C%.2f V%d",
                startTick, open, high, low, close, volume);
    }
}
