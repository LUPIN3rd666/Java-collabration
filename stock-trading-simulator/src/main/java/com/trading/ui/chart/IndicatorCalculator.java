package com.trading.ui.chart;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure technical-indicator math for the chart layer.
 *
 * <p>All series are the same length as the input closes. A value is
 * {@link Double#NaN} while the window is incomplete, so callers can simply skip
 * it ("tick 不足时静默跳过").</p>
 */
public final class IndicatorCalculator {

    public static final int MA_SHORT = 5;
    public static final int MA_MID = 10;
    public static final int MA_LONG = 20;
    public static final int MACD_FAST = 12;
    public static final int MACD_SLOW = 26;
    public static final int MACD_SIGNAL = 9;

    private IndicatorCalculator() {
    }

    public static IndicatorSeries compute(List<Double> closes) {
        if (closes == null || closes.isEmpty()) {
            return IndicatorSeries.empty();
        }
        List<Double> ma5 = sma(closes, MA_SHORT);
        List<Double> ma10 = sma(closes, MA_MID);
        List<Double> ma20 = sma(closes, MA_LONG);

        List<Double> fast = ema(closes, MACD_FAST);
        List<Double> slow = ema(closes, MACD_SLOW);
        List<Double> dif = new ArrayList<>(closes.size());
        for (int i = 0; i < closes.size(); i++) {
            if (i < MACD_SLOW - 1) {
                dif.add(Double.NaN);
            } else {
                dif.add(fast.get(i) - slow.get(i));
            }
        }
        List<Double> dea = emaStartingAt(dif, MACD_SIGNAL, MACD_SLOW - 1);
        List<Double> hist = new ArrayList<>(closes.size());
        for (int i = 0; i < closes.size(); i++) {
            double d = dif.get(i);
            double e = dea.get(i);
            hist.add(Double.isFinite(d) && Double.isFinite(e) ? 2.0 * (d - e) : Double.NaN);
        }
        return new IndicatorSeries(ma5, ma10, ma20, dif, dea, hist);
    }

    /**
     * Simple moving average; first {@code period-1} values are NaN.
     */
    public static List<Double> sma(List<Double> values, int period) {
        List<Double> result = new ArrayList<>(values.size());
        double sum = 0.0;
        for (int i = 0; i < values.size(); i++) {
            double value = values.get(i);
            sum += value;
            if (i >= period) {
                sum -= values.get(i - period);
            }
            result.add(i >= period - 1 ? sum / period : Double.NaN);
        }
        return result;
    }

    /**
     * Exponential moving average seeded with the first value.
     */
    public static List<Double> ema(List<Double> values, int period) {
        List<Double> result = new ArrayList<>(values.size());
        double alpha = 2.0 / (period + 1.0);
        double previous = Double.NaN;
        for (int i = 0; i < values.size(); i++) {
            double value = values.get(i);
            if (!Double.isFinite(previous)) {
                previous = value;
            } else {
                previous = value * alpha + previous * (1.0 - alpha);
            }
            result.add(previous);
        }
        return result;
    }

    /**
     * EMA that only starts at {@code startIndex}; earlier entries stay NaN.
     */
    private static List<Double> emaStartingAt(List<Double> values, int period, int startIndex) {
        List<Double> result = new ArrayList<>(values.size());
        double alpha = 2.0 / (period + 1.0);
        double previous = Double.NaN;
        for (int i = 0; i < values.size(); i++) {
            double value = values.get(i);
            if (i < startIndex || !Double.isFinite(value)) {
                result.add(Double.NaN);
                continue;
            }
            if (!Double.isFinite(previous)) {
                previous = value;
            } else {
                previous = value * alpha + previous * (1.0 - alpha);
            }
            result.add(previous);
        }
        return result;
    }
}
