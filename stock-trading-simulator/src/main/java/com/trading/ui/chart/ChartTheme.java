package com.trading.ui.chart;

import javafx.scene.paint.Color;

/**
 * Canvas colours. Kept out of the pure data layer.
 */
public final class ChartTheme {

    public final Color background = Color.web("#0b1018");
    public final Color grid = Color.web("#1c2635");
    public final Color axisText = Color.web("#8a97a8");
    public final Color up = Color.web("#ef5350");
    public final Color down = Color.web("#26a69a");
    public final Color line = Color.web("#4fc3f7");
    public final Color lastPrice = Color.web("#ffd54f");
    public final Color crosshair = Color.web("#aab6c6");
    public final Color volumeUp = Color.web("#ef5350", 0.55);
    public final Color volumeDown = Color.web("#26a69a", 0.55);
    public final Color depthBid = Color.web("#ef5350", 0.75);
    public final Color depthAsk = Color.web("#26a69a", 0.75);
    public final Color tooltipBackground = Color.web("#16202d", 0.95);
    public final Color tooltipText = Color.web("#e6edf3");
    public final Color ma5 = Color.web("#f6c85f");
    public final Color ma10 = Color.web("#4fc3f7");
    public final Color ma20 = Color.web("#b388ff");
    public final Color macdDif = Color.web("#4fc3f7");
    public final Color macdDea = Color.web("#f6c85f");
    public final Color macdHistUp = Color.web("#ef5350", 0.75);
    public final Color macdHistDown = Color.web("#26a69a", 0.75);

    public static ChartTheme dark() {
        return new ChartTheme();
    }
}
