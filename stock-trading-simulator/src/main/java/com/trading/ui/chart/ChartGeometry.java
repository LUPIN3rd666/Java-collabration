package com.trading.ui.chart;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure coordinate mapping between data space and canvas pixels.
 *
 * <p>No JavaFX imports: this is deliberately testable without a toolkit.
 * The renderer only asks this class where to draw; it never decides which data
 * to keep.</p>
 */
public final class ChartGeometry {

    private final double width;
    private final double height;
    private final double left;
    private final double top;
    private final double right;
    private final double bottom;

    private final int minTick;
    private final int maxTick;
    private final double minValue;
    private final double maxValue;

    public ChartGeometry(double width, double height,
                         double left, double top, double right, double bottom,
                         int minTick, int maxTick, double minValue, double maxValue) {
        if (!(width > 0) || !(height > 0)) {
            throw new IllegalArgumentException("width/height must be positive");
        }
        if (left < 0 || top < 0 || right < 0 || bottom < 0) {
            throw new IllegalArgumentException("padding must be non-negative");
        }
        if (left + right >= width || top + bottom >= height) {
            throw new IllegalArgumentException("padding leaves no plot area");
        }
        if (maxTick < minTick) {
            throw new IllegalArgumentException("maxTick < minTick");
        }
        if (!(maxValue >= minValue) || !Double.isFinite(minValue)
                || !Double.isFinite(maxValue)) {
            throw new IllegalArgumentException("invalid value range: " + minValue + ".." + maxValue);
        }
        this.width = width;
        this.height = height;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.minTick = minTick;
        this.maxTick = maxTick;
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    public double xForTick(int tick) {
        if (maxTick == minTick) {
            return left + plotWidth() / 2.0;
        }
        double ratio = (double) (tick - minTick) / (maxTick - minTick);
        return left + ratio * plotWidth();
    }

    public int tickAtX(double x) {
        if (maxTick == minTick) {
            return minTick;
        }
        double ratio = (x - left) / plotWidth();
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        return (int) Math.round(minTick + ratio * (maxTick - minTick));
    }

    public double yForValue(double value) {
        if (maxValue == minValue) {
            return top + plotHeight() / 2.0;
        }
        double ratio = (maxValue - value) / (maxValue - minValue);
        return top + ratio * plotHeight();
    }

    public double valueAtY(double y) {
        if (maxValue == minValue) {
            return minValue;
        }
        double ratio = (y - top) / plotHeight();
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        return maxValue - ratio * (maxValue - minValue);
    }

    public double plotWidth() {
        return width - left - right;
    }

    public double plotHeight() {
        return height - top - bottom;
    }

    public double getLeft() {
        return left;
    }

    public double getTop() {
        return top;
    }

    public double getRight() {
        return right;
    }

    public double getBottom() {
        return bottom;
    }

    public int getMinTick() {
        return minTick;
    }

    public int getMaxTick() {
        return maxTick;
    }

    public double getMinValue() {
        return minValue;
    }

    public double getMaxValue() {
        return maxValue;
    }

    /**
     * @return 4-6 "nice" value grid lines inside the range
     */
    public List<Double> niceValueTicks() {
        List<Double> ticks = new ArrayList<>();
        if (maxValue == minValue) {
            ticks.add(minValue);
            return ticks;
        }
        double rawStep = (maxValue - minValue) / 5.0;
        double step = niceStep(rawStep);
        double start = Math.ceil(minValue / step) * step;
        for (double value = start; value <= maxValue + step * 1e-9; value += step) {
            ticks.add(value);
            if (ticks.size() >= 8) {
                break;
            }
        }
        if (ticks.isEmpty()) {
            ticks.add(minValue);
        }
        return ticks;
    }

    private static double niceStep(double raw) {
        if (!(raw > 0) || !Double.isFinite(raw)) {
            return 1.0;
        }
        double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        double normalized = raw / magnitude;
        double nice;
        if (normalized <= 1.0) {
            nice = 1.0;
        } else if (normalized <= 2.0) {
            nice = 2.0;
        } else if (normalized <= 5.0) {
            nice = 5.0;
        } else {
            nice = 10.0;
        }
        return nice * magnitude;
    }
}
