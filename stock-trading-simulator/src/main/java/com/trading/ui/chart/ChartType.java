package com.trading.ui.chart;

/**
 * Price chart presentation mode.
 */
public enum ChartType {

    LINE("分时"),
    CANDLE("K线");

    private final String label;

    ChartType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
