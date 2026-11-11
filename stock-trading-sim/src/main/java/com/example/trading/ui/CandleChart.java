package com.example.trading.ui;

import com.example.trading.model.Candle;
import javafx.collections.ObservableList;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * Canvas 手绘蜡烛图。
 */
public class CandleChart extends Pane {

    private static final Color BULL = Color.web("#26a69a");
    private static final Color BEAR = Color.web("#ef5350");
    private static final Color GRID = Color.web("#2a2a2a");
    private static final Color AXIS = Color.web("#888888");
    private static final Color BG   = Color.web("#1a1a1a");

    private final Canvas canvas = new Canvas();
    private final ObservableList<Candle> data;

    public CandleChart(ObservableList<Candle> data) {
        this.data = data;
        getChildren().add(canvas);
        widthProperty().addListener((o, a, b) -> redraw());
        heightProperty().addListener((o, a, b) -> redraw());
        data.addListener((javafx.collections.ListChangeListener<Candle>) c -> redraw());
        redraw();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        redraw();
    }

    private void redraw() {
        double w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(BG);
        g.fillRect(0, 0, w, h);

        List<Candle> list = data;
        if (list == null || list.isEmpty()) {
            g.setFill(AXIS);
            g.setFont(Font.font("Monospaced", 12));
            g.fillText("等待成交...", 12, 20);
            return;
        }

        double hi = Double.MIN_VALUE, lo = Double.MAX_VALUE;
        for (Candle c : list) {
            hi = Math.max(hi, c.high);
            lo = Math.min(lo, c.low);
        }
        if (hi == lo) { hi += 1; lo -= 1; }
        double pad = (hi - lo) * 0.08;
        hi += pad; lo -= pad;

        double left = 8, right = 60, top = 10, bottom = 24;
        double plotW = w - left - right, plotH = h - top - bottom;
        int n = list.size();
        double slot = plotW / Math.max(n, 1);
        double bodyW = Math.max(1.5, slot * 0.6);

        g.setStroke(GRID);
        g.setLineWidth(1);
        g.setFill(AXIS);
        g.setFont(Font.font("Monospaced", 10));
        int gridLines = 5;
        for (int i = 0; i <= gridLines; i++) {
            double y = top + plotH * i / gridLines;
            g.strokeLine(left, y, left + plotW, y);
            double price = hi - (hi - lo) * i / gridLines;
            g.fillText(String.format("%.2f", price), left + plotW + 6, y + 3);
        }

        for (int i = 0; i < n; i++) {
            Candle c = list.get(i);
            double x = left + slot * i + slot / 2;
            double yHigh  = priceToY(c.high,  hi, lo, top, plotH);
            double yLow   = priceToY(c.low,   hi, lo, top, plotH);
            double yOpen  = priceToY(c.open,  hi, lo, top, plotH);
            double yClose = priceToY(c.close, hi, lo, top, plotH);

            g.setStroke(c.isBullish() ? BULL : BEAR);
            g.setLineWidth(1);
            g.strokeLine(x, yHigh, x, yLow);

            double bodyTop = Math.min(yOpen, yClose);
            double bodyH   = Math.max(1, Math.abs(yClose - yOpen));
            g.setFill(c.isBullish() ? BULL : BEAR);
            g.fillRect(x - bodyW / 2, bodyTop, bodyW, bodyH);
        }

        Candle last = list.get(n - 1);
        double yLast = priceToY(last.close, hi, lo, top, plotH);
        g.setStroke(Color.web("#ffb74d"));
        g.setLineDashes(4, 4);
        g.strokeLine(left, yLast, left + plotW, yLast);
        g.setLineDashes(null);

        g.setFill(AXIS);
        g.setFont(Font.font("Monospaced", 9));
        drawTimeLabel(g, list.get(0).bucketStartMs, left + slot * 0.5, top + plotH + 14);
        drawTimeLabel(g, list.get(n / 2).bucketStartMs, left + slot * (n / 2 + 0.5), top + plotH + 14);
        drawTimeLabel(g, list.get(n - 1).bucketStartMs, left + slot * (n - 0.5), top + plotH + 14);
    }

    private static double priceToY(double p, double hi, double lo, double top, double plotH) {
        return top + (hi - p) / (hi - lo) * plotH;
    }

    private static void drawTimeLabel(GraphicsContext g, long ms, double x, double y) {
        java.time.LocalTime t = java.time.Instant.ofEpochMilli(ms)
                .atZone(java.time.ZoneId.systemDefault()).toLocalTime();
        String s = String.format("%02d:%02d:%02d", t.getHour(), t.getMinute(), t.getSecond());
        g.fillText(s, x - 22, y);
    }
}
