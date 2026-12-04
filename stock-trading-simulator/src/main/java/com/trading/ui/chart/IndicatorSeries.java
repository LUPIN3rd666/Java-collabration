package com.trading.ui.chart;

import java.util.Collections;
import java.util.List;

/**
 * MA and MACD series aligned one-to-one with the bars of a chart snapshot.
 *
 * <p>Values are {@link Double#NaN} until enough bars exist; renderers must skip
 * non-finite values instead of failing. The class is pure Java.</p>
 */
public final class IndicatorSeries {

    private final List<Double> ma5;
    private final List<Double> ma10;
    private final List<Double> ma20;
    private final List<Double> dif;
    private final List<Double> dea;
    private final List<Double> hist;

    public IndicatorSeries(List<Double> ma5, List<Double> ma10, List<Double> ma20,
                           List<Double> dif, List<Double> dea, List<Double> hist) {
        this.ma5 = Collections.unmodifiableList(ma5);
        this.ma10 = Collections.unmodifiableList(ma10);
        this.ma20 = Collections.unmodifiableList(ma20);
        this.dif = Collections.unmodifiableList(dif);
        this.dea = Collections.unmodifiableList(dea);
        this.hist = Collections.unmodifiableList(hist);
    }

    public static IndicatorSeries empty() {
        return new IndicatorSeries(List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of());
    }

    public List<Double> getMa5() {
        return ma5;
    }

    public List<Double> getMa10() {
        return ma10;
    }

    public List<Double> getMa20() {
        return ma20;
    }

    public List<Double> getDif() {
        return dif;
    }

    public List<Double> getDea() {
        return dea;
    }

    public List<Double> getHist() {
        return hist;
    }

    public boolean isEmpty() {
        return ma5.isEmpty() && dif.isEmpty();
    }
}
