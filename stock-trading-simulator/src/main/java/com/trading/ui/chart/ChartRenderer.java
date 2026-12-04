package com.trading.ui.chart;

import com.trading.model.DepthLevel;
import com.trading.model.MarketDepth;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Canvas rendering layer.
 *
 * <p>It only maps values through {@link ChartGeometry} and draws. It never
 * removes, sorts or aggregates points; those decisions belong to
 * {@link PriceChartDataModel}, {@link EquityChartDataModel} and
 * {@link IndicatorCalculator}.</p>
 *
 * <p>The viewport (start/end tick) is supplied by the controller for zoom and
 * pan. The renderer culls pixels outside the viewport but never trims the
 * snapshot lists.</p>
 */
public final class ChartRenderer {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm");
    private static final Font AXIS_FONT = Font.font("Consolas", 10);
    private static final Font LABEL_FONT = Font.font("Consolas", 10);

    private final ChartTheme theme;

    public ChartRenderer(ChartTheme theme) {
        this.theme = theme;
    }

    public void renderPrice(GraphicsContext gc, double width, double height,
                            ChartSnapshot snapshot, ChartType type,
                            int viewStart, int viewEnd,
                            boolean showMa5, boolean showMa10, boolean showMa20,
                            double crosshairX, double crosshairY) {
        clear(gc, width, height);
        if (width < 80 || height < 60 || width > 10_000 || height > 10_000) {
            return;
        }
        if (snapshot == null || snapshot.isEmpty()) {
            drawEmpty(gc, width, height, "等待行情数据");
            return;
        }

        ChartGeometry geometry = priceGeometry(width, height, snapshot, viewStart, viewEnd);
        drawGrid(gc, geometry);
        drawPriceAxis(gc, geometry);
        drawTimeAxis(gc, geometry, snapshot);

        if (type == ChartType.CANDLE) {
            drawCandles(gc, geometry, snapshot);
        } else {
            drawLine(gc, geometry, snapshot);
        }
        drawMa(gc, geometry, snapshot, showMa5, showMa10, showMa20);
        drawLastPrice(gc, geometry, snapshot);
        drawMaLegend(gc, snapshot, showMa5, showMa10, showMa20);

        if (crosshairX >= geometry.getLeft()
                && crosshairX <= geometry.getLeft() + geometry.plotWidth()) {
            drawCrosshair(gc, geometry, crosshairX, crosshairY);
        }
    }

    public void renderVolume(GraphicsContext gc, double width, double height,
                             ChartSnapshot snapshot, int viewStart, int viewEnd,
                             double crosshairX) {
        clear(gc, width, height);
        if (width < 80 || height < 40 || width > 10_000 || height > 10_000) {
            return;
        }
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }

        ChartGeometry geometry = new ChartGeometry(width, height, 58, 8, 14, 16,
                Math.max(1, viewStart), Math.max(1, viewEnd),
                0.0, Math.max(1.0, snapshot.getMaxVolume()));
        List<Candle> bars = visibleBars(snapshot, viewStart, viewEnd);
        if (bars.isEmpty()) {
            return;
        }

        gc.setFill(theme.grid);
        gc.fillRect(geometry.getLeft(), geometry.getTop(),
                geometry.plotWidth(), 0.6);

        double slot = geometry.plotWidth() / bars.size();
        double barWidth = Math.max(1.0, slot * 0.62);
        for (Candle bar : bars) {
            double x = geometry.xForTick(bar.getEndTick()) - barWidth / 2.0;
            double h = geometry.plotHeight() * bar.getVolume()
                    / Math.max(1.0, snapshot.getMaxVolume());
            gc.setFill(bar.isBullish() ? theme.volumeUp : theme.volumeDown);
            gc.fillRect(x, geometry.getTop() + geometry.plotHeight() - h,
                    barWidth, h);
        }

        gc.setFill(theme.axisText);
        gc.setFont(AXIS_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.TOP);
        gc.fillText("VOL " + compact(snapshot.getMaxVolume()),
                geometry.getLeft() + 2, 1);

        if (crosshairX >= geometry.getLeft()
                && crosshairX <= geometry.getLeft() + geometry.plotWidth()) {
            drawVerticalCrosshair(gc, geometry, crosshairX, height);
        }
    }

    public void renderEquity(GraphicsContext gc, double width, double height,
                             LineSnapshot snapshot, int viewStart, int viewEnd,
                             double crosshairX) {
        clear(gc, width, height);
        if (width < 80 || height < 40 || width > 10_000 || height > 10_000) {
            return;
        }
        if (snapshot == null || snapshot.isEmpty()) {
            drawEmpty(gc, width, height, "暂无资产曲线");
            return;
        }
        List<TickPoint> points = visiblePoints(snapshot, viewStart, viewEnd);
        if (points.isEmpty()) {
            drawEmpty(gc, width, height, "该区间暂无资产数据");
            return;
        }

        double min = snapshot.getMinValue();
        double max = snapshot.getMaxValue();
        if (min == max) {
            double pad = Math.max(1.0, Math.abs(min) * 0.001);
            min -= pad;
            max += pad;
        }
        ChartGeometry geometry = new ChartGeometry(width, height, 64, 8, 14, 16,
                Math.max(1, viewStart), Math.max(1, viewEnd), min, max);

        drawIndicatorGrid(gc, geometry);
        gc.setStroke(theme.line);
        gc.setLineWidth(1.5);
        gc.beginPath();
        boolean first = true;
        for (TickPoint point : points) {
            double x = geometry.xForTick(point.getTick());
            double y = geometry.yForValue(point.getPrice());
            if (first) {
                gc.moveTo(x, y);
                first = false;
            } else {
                gc.lineTo(x, y);
            }
        }
        gc.stroke();

        gc.setFill(theme.axisText);
        gc.setFont(AXIS_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(compact((long) snapshot.getMaxValue()),
                geometry.getLeft() + 2, geometry.getTop() + 4);
        gc.fillText(compact((long) snapshot.getMinValue()),
                geometry.getLeft() + 2,
                geometry.getTop() + geometry.plotHeight() - 4);

        if (crosshairX >= geometry.getLeft()
                && crosshairX <= geometry.getLeft() + geometry.plotWidth()) {
            drawVerticalCrosshair(gc, geometry, crosshairX, height);
        }
    }

    /**
     * MACD sub-chart: DIF line, DEA line and the MACD histogram.
     */
    public void renderMacd(GraphicsContext gc, double width, double height,
                           ChartSnapshot snapshot, int viewStart, int viewEnd,
                           double crosshairX) {
        clear(gc, width, height);
        if (width < 80 || height < 40 || width > 10_000 || height > 10_000) {
            return;
        }
        if (snapshot == null || snapshot.isEmpty()
                || snapshot.getIndicators() == null
                || snapshot.getIndicators().isEmpty()) {
            drawEmpty(gc, width, height, "MACD 数据不足");
            return;
        }

        List<Candle> bars = visibleBars(snapshot, viewStart, viewEnd);
        if (bars.isEmpty()) {
            return;
        }
        List<Double> dif = snapshot.getIndicators().getDif();
        List<Double> dea = snapshot.getIndicators().getDea();
        List<Double> hist = snapshot.getIndicators().getHist();

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        boolean any = false;
        for (int i = 0; i < bars.size(); i++) {
            int index = indexOf(snapshot, bars.get(i));
            for (List<Double> series : List.of(dif, dea, hist)) {
                double value = valueAt(series, index);
                if (Double.isFinite(value)) {
                    any = true;
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
            }
        }
        if (!any) {
            drawEmpty(gc, width, height, "MACD 数据不足");
            return;
        }
        if (min == max) {
            min -= 0.01;
            max += 0.01;
        }
        // Keep zero inside the MACD axis so the histogram baseline is visible.
        min = Math.min(min, 0.0);
        max = Math.max(max, 0.0);
        double pad = (max - min) * 0.08;
        min -= pad;
        max += pad;

        ChartGeometry geometry = new ChartGeometry(width, height, 58, 8, 14, 16,
                Math.max(1, viewStart), Math.max(1, viewEnd), min, max);
        drawIndicatorGrid(gc, geometry);

        double zeroY = geometry.yForValue(0.0);
        if (zeroY >= geometry.getTop() && zeroY <= geometry.getTop() + geometry.plotHeight()) {
            gc.setStroke(theme.axisText);
            gc.setLineWidth(0.6);
            gc.strokeLine(geometry.getLeft(), zeroY,
                    geometry.getLeft() + geometry.plotWidth(), zeroY);
        }

        double slot = geometry.plotWidth() / Math.max(1, bars.size());
        double barWidth = Math.max(1.0, slot * 0.55);
        for (Candle bar : bars) {
            int index = indexOf(snapshot, bar);
            double value = valueAt(hist, index);
            if (!Double.isFinite(value)) {
                continue;
            }
            double x = geometry.xForTick(bar.getEndTick()) - barWidth / 2.0;
            double y = geometry.yForValue(value);
            gc.setFill(value >= 0 ? theme.macdHistUp : theme.macdHistDown);
            gc.fillRect(x, Math.min(y, zeroY), barWidth, Math.max(1, Math.abs(zeroY - y)));
        }

        drawSeriesLine(gc, geometry, snapshot, bars, dif, theme.macdDif);
        drawSeriesLine(gc, geometry, snapshot, bars, dea, theme.macdDea);

        gc.setFont(AXIS_FONT);
        gc.setTextBaseline(VPos.TOP);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFill(theme.macdDif);
        gc.fillText("DIF", geometry.getLeft() + 2, 1);
        gc.setFill(theme.macdDea);
        gc.fillText("DEA", geometry.getLeft() + 30, 1);

        if (crosshairX >= geometry.getLeft()
                && crosshairX <= geometry.getLeft() + geometry.plotWidth()) {
            drawVerticalCrosshair(gc, geometry, crosshairX, height);
        }
    }

    public void renderDepth(GraphicsContext gc, double width, double height,
                            MarketDepth depth, double preClose) {
        clear(gc, width, height);
        if (width < 60 || height < 80 || width > 10_000 || height > 10_000) {
            return;
        }
        if (depth == null) {
            drawEmpty(gc, width, height, "暂无盘口");
            return;
        }

        List<DepthLevel> asks = depth.getAsks();
        List<DepthLevel> bids = depth.getBids();
        int rows = Math.max(1, asks.size() + bids.size());
        double rowHeight = Math.min(28.0, (height - 18) / rows);
        double maxQty = 1;
        for (DepthLevel level : asks) {
            maxQty = Math.max(maxQty, level.getQuantity());
        }
        for (DepthLevel level : bids) {
            maxQty = Math.max(maxQty, level.getQuantity());
        }

        gc.setFont(LABEL_FONT);
        gc.setTextBaseline(VPos.CENTER);
        double y = 16;
        for (DepthLevel level : asks) {
            y += rowHeight;
            drawDepthRow(gc, width, y, rowHeight, level, maxQty, theme.depthAsk, true);
        }
        gc.setStroke(theme.grid);
        gc.setLineWidth(0.8);
        gc.strokeLine(0, y, width, y);

        for (DepthLevel level : bids) {
            y += rowHeight;
            drawDepthRow(gc, width, y, rowHeight, level, maxQty, theme.depthBid, false);
        }

        if (preClose > 0) {
            gc.setFill(theme.axisText);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.fillText("PREV " + money(preClose), 2, 8);
        }
    }

    public static ChartGeometry priceGeometry(double width, double height,
                                              ChartSnapshot snapshot,
                                              int viewStart, int viewEnd) {
        double min = snapshot.getMinPrice();
        double max = snapshot.getMaxPrice();
        if (min == max) {
            double pad = Math.max(0.01, Math.abs(min) * 0.002);
            min -= pad;
            max += pad;
        }
        int start = Math.max(1, viewStart);
        int end = Math.max(start + 1, viewEnd);
        return new ChartGeometry(width, height, 58, 14, 14, 22, start, end, min, max);
    }

    private void drawCashCrosshair(GraphicsContext gc, double x, double y,
                                   double width, double height) {
        gc.setStroke(theme.crosshair);
        gc.setLineWidth(0.8);
        gc.setLineDashes(4, 4);
        gc.strokeLine(x, 0, x, height);
        gc.strokeLine(0, y, width, y);
        gc.setLineDashes();
    }

    private void drawDepthRow(GraphicsContext gc, double width, double y,
                              double rowHeight, DepthLevel level, double maxQty,
                              Color color, boolean ask) {
        double barWidth = Math.max(2, (width - 90) * (level.getQuantity() / maxQty));
        double x = ask ? width - 4 - barWidth : 4;
        gc.setFill(color);
        gc.fillRect(x, y, Math.max(1, barWidth), Math.max(1, rowHeight - 2));

        gc.setFill(theme.tooltipText);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.fillText(money(level.getPrice()), 4, y + rowHeight / 2);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.fillText(String.valueOf(level.getQuantity()), width - 4, y + rowHeight / 2);
    }

    private void drawGrid(GraphicsContext gc, ChartGeometry geometry) {
        gc.setLineWidth(0.6);
        for (double value : geometry.niceValueTicks()) {
            double y = geometry.yForValue(value);
            gc.setStroke(theme.grid);
            gc.strokeLine(geometry.getLeft(), y,
                    geometry.getLeft() + geometry.plotWidth(), y);
        }

        int lines = 6;
        gc.setStroke(theme.grid);
        gc.setLineDashes(2, 6);
        for (int i = 0; i <= lines; i++) {
            double x = geometry.getLeft() + geometry.plotWidth() * i / lines;
            gc.strokeLine(x, geometry.getTop(), x,
                    geometry.getTop() + geometry.plotHeight());
        }
        gc.setLineDashes();
    }

    private void drawIndicatorGrid(GraphicsContext gc, ChartGeometry geometry) {
        gc.setStroke(theme.grid);
        gc.setLineWidth(0.6);
        gc.setLineDashes(2, 5);
        for (double value : geometry.niceValueTicks()) {
            double y = geometry.yForValue(value);
            gc.strokeLine(geometry.getLeft(), y,
                    geometry.getLeft() + geometry.plotWidth(), y);
        }
        gc.setLineDashes();
    }

    private void drawPriceAxis(GraphicsContext gc, ChartGeometry geometry) {
        gc.setFill(theme.axisText);
        gc.setFont(AXIS_FONT);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setTextBaseline(VPos.CENTER);

        for (double value : geometry.niceValueTicks()) {
            gc.fillText(String.format(java.util.Locale.US, "%.2f", value),
                    geometry.getLeft() - 4, geometry.yForValue(value));
        }
    }

    private void drawTimeAxis(GraphicsContext gc, ChartGeometry geometry, ChartSnapshot snapshot) {
        List<Candle> bars = visibleBars(snapshot, geometry.getMinTick(), geometry.getMaxTick());
        if (bars.isEmpty()) {
            return;
        }
        gc.setFill(theme.axisText);
        gc.setFont(AXIS_FONT);
        gc.setTextBaseline(VPos.TOP);

        int middle = bars.size() / 2;
        drawTimeLabel(gc, geometry, bars.get(0).getEndTick(),
                bars.get(0).getTime().format(TIME), TextAlignment.LEFT);
        drawTimeLabel(gc, geometry, bars.get(middle).getEndTick(),
                bars.get(middle).getTime().format(TIME), TextAlignment.CENTER);
        drawTimeLabel(gc, geometry, bars.get(bars.size() - 1).getEndTick(),
                bars.get(bars.size() - 1).getTime().format(TIME), TextAlignment.RIGHT);
    }

    private void drawTimeLabel(GraphicsContext gc, ChartGeometry geometry, int tick,
                               String label, TextAlignment alignment) {
        gc.setTextAlign(alignment);
        gc.fillText(label, geometry.xForTick(tick),
                geometry.getTop() + geometry.plotHeight() + 4);
    }

    private void drawCandles(GraphicsContext gc, ChartGeometry geometry, ChartSnapshot snapshot) {
        List<Candle> bars = visibleBars(snapshot, geometry.getMinTick(), geometry.getMaxTick());
        if (bars.isEmpty()) {
            return;
        }
        gc.setLineDashes();
        double slot = geometry.plotWidth() / bars.size();
        double bodyWidth = Math.max(2.0, Math.min(18.0, slot * 0.62));

        for (Candle bar : bars) {
            double center = geometry.xForTick((bar.getStartTick() + bar.getEndTick()) / 2);
            double highY = geometry.yForValue(bar.getHigh());
            double lowY = geometry.yForValue(bar.getLow());
            double openY = geometry.yForValue(bar.getOpen());
            double closeY = geometry.yForValue(bar.getClose());
            Color color = bar.isBullish() ? theme.up : theme.down;

            gc.setStroke(color);
            gc.setLineWidth(1.1);
            gc.strokeLine(center, highY, center, lowY);

            double bodyTop = Math.min(openY, closeY);
            double bodyHeight = Math.abs(openY - closeY);
            gc.setFill(color);
            if (bodyHeight < 1.2) {
                gc.fillRect(center - bodyWidth / 2.0, bodyTop - 0.6, bodyWidth, 1.2);
            } else {
                gc.fillRect(center - bodyWidth / 2.0, bodyTop, bodyWidth, bodyHeight);
            }
        }
    }

    /**
     * Stair-step price line: hold the previous price until the next tick.
     */
    private void drawLine(GraphicsContext gc, ChartGeometry geometry, ChartSnapshot snapshot) {
        List<TickPoint> points = visiblePoints(snapshot, geometry.getMinTick(), geometry.getMaxTick());
        if (points.isEmpty()) {
            return;
        }
        gc.setLineDashes();
        gc.setStroke(theme.line);
        gc.setLineWidth(1.5);
        gc.beginPath();

        TickPoint first = points.get(0);
        double previousX = geometry.xForTick(first.getTick());
        double previousY = geometry.yForValue(first.getPrice());
        gc.moveTo(previousX, previousY);
        for (int i = 1; i < points.size(); i++) {
            TickPoint point = points.get(i);
            double x = geometry.xForTick(point.getTick());
            double y = geometry.yForValue(point.getPrice());
            gc.lineTo(x, previousY);
            gc.lineTo(x, y);
            previousX = x;
            previousY = y;
        }
        gc.stroke();
    }

    private void drawMa(GraphicsContext gc, ChartGeometry geometry, ChartSnapshot snapshot,
                        boolean showMa5, boolean showMa10, boolean showMa20) {
        if (snapshot.getIndicators() == null) {
            return;
        }
        List<Candle> bars = snapshot.getBars();
        if (showMa5) {
            drawIndicatorLine(gc, geometry, bars, snapshot.getIndicators().getMa5(), theme.ma5);
        }
        if (showMa10) {
            drawIndicatorLine(gc, geometry, bars, snapshot.getIndicators().getMa10(), theme.ma10);
        }
        if (showMa20) {
            drawIndicatorLine(gc, geometry, bars, snapshot.getIndicators().getMa20(), theme.ma20);
        }
    }

    private void drawMaLegend(GraphicsContext gc, ChartSnapshot snapshot,
                              boolean showMa5, boolean showMa10, boolean showMa20) {
        if (!showMa5 && !showMa10 && !showMa20) {
            return;
        }
        gc.setFont(AXIS_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.TOP);
        double x = 66;
        if (showMa5) {
            gc.setFill(theme.ma5);
            gc.fillText("MA5", x, 2);
            x += 34;
        }
        if (showMa10) {
            gc.setFill(theme.ma10);
            gc.fillText("MA10", x, 2);
            x += 40;
        }
        if (showMa20) {
            gc.setFill(theme.ma20);
            gc.fillText("MA20", x, 2);
        }
    }

    private void drawIndicatorLine(GraphicsContext gc, ChartGeometry geometry,
                                   List<Candle> bars, List<Double> values, Color color) {
        if (values == null || values.isEmpty()) {
            return;
        }
        gc.setStroke(color);
        gc.setLineWidth(1.2);
        gc.setLineDashes();
        gc.beginPath();
        boolean first = true;
        for (int i = 0; i < bars.size(); i++) {
            Candle bar = bars.get(i);
            if (bar.getEndTick() < geometry.getMinTick()
                    || bar.getEndTick() > geometry.getMaxTick()) {
                continue;
            }
            double value = valueAt(values, i);
            if (!Double.isFinite(value)) {
                continue;
            }
            double x = geometry.xForTick(bar.getEndTick());
            double y = geometry.yForValue(value);
            if (first) {
                gc.moveTo(x, y);
                first = false;
            } else {
                gc.lineTo(x, y);
            }
        }
        if (!first) {
            gc.stroke();
        }
    }

    private void drawSeriesLine(GraphicsContext gc, ChartGeometry geometry,
                                ChartSnapshot snapshot, List<Candle> visibleBars,
                                List<Double> values, Color color) {
        if (values == null || values.isEmpty()) {
            return;
        }
        gc.setStroke(color);
        gc.setLineWidth(1.3);
        gc.beginPath();
        boolean first = true;
        for (Candle bar : visibleBars) {
            int index = snapshot.getBars().indexOf(bar);
            double value = valueAt(values, index);
            if (!Double.isFinite(value)) {
                continue;
            }
            double x = geometry.xForTick(bar.getEndTick());
            double y = geometry.yForValue(value);
            if (first) {
                gc.moveTo(x, y);
                first = false;
            } else {
                gc.lineTo(x, y);
            }
        }
        if (!first) {
            gc.stroke();
        }
    }

    private void drawLastPrice(GraphicsContext gc, ChartGeometry geometry, ChartSnapshot snapshot) {
        double y = geometry.yForValue(snapshot.getLastPrice());
        if (y < geometry.getTop() || y > geometry.getTop() + geometry.plotHeight()) {
            return;
        }
        gc.setStroke(theme.lastPrice);
        gc.setLineWidth(0.8);
        gc.setLineDashes(5, 4);
        gc.strokeLine(geometry.getLeft(), y,
                geometry.getLeft() + geometry.plotWidth(), y);
        gc.setLineDashes();

        gc.setFill(theme.lastPrice);
        gc.setFont(AXIS_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(String.format(java.util.Locale.US, "%.2f", snapshot.getLastPrice()),
                geometry.getLeft() + geometry.plotWidth() + 2, y);
    }

    private void drawCrosshair(GraphicsContext gc, ChartGeometry geometry,
                               double x, double y) {
        gc.setStroke(theme.crosshair);
        gc.setLineWidth(0.7);
        gc.setLineDashes(3, 3);
        gc.strokeLine(x, geometry.getTop(), x,
                geometry.getTop() + geometry.plotHeight());
        if (y >= geometry.getTop() && y <= geometry.getTop() + geometry.plotHeight()) {
            gc.strokeLine(geometry.getLeft(), y,
                    geometry.getLeft() + geometry.plotWidth(), y);
        }
        gc.setLineDashes();
    }

    private void drawVerticalCrosshair(GraphicsContext gc, ChartGeometry geometry,
                                       double x, double height) {
        gc.setStroke(theme.crosshair);
        gc.setLineWidth(0.7);
        gc.setLineDashes(3, 3);
        gc.strokeLine(x, geometry.getTop(), x, height - 2);
        gc.setLineDashes();
    }

    private void drawEmpty(GraphicsContext gc, double width, double height, String text) {
        gc.setFill(theme.axisText);
        gc.setFont(Font.font("Microsoft YaHei", 12));
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(text, width / 2.0, height / 2.0);
    }

    private void clear(GraphicsContext gc, double width, double height) {
        gc.setFill(theme.background);
        gc.fillRect(0, 0, width, height);
    }

    private static List<Candle> visibleBars(ChartSnapshot snapshot, int start, int end) {
        List<Candle> result = new ArrayList<>();
        for (Candle bar : snapshot.getBars()) {
            if (bar.getEndTick() >= start && bar.getStartTick() <= end) {
                result.add(bar);
            }
        }
        return result;
    }

    private static List<TickPoint> visiblePoints(ChartSnapshot snapshot, int start, int end) {
        List<TickPoint> result = new ArrayList<>();
        for (TickPoint point : snapshot.getLinePoints()) {
            if (point.getTick() >= start && point.getTick() <= end) {
                result.add(point);
            }
        }
        return result;
    }

    private static List<TickPoint> visiblePoints(LineSnapshot snapshot, int start, int end) {
        List<TickPoint> result = new ArrayList<>();
        for (TickPoint point : snapshot.getPoints()) {
            if (point.getTick() >= start && point.getTick() <= end) {
                result.add(point);
            }
        }
        return result;
    }

    private static int indexOf(ChartSnapshot snapshot, Candle bar) {
        return snapshot.getBars().indexOf(bar);
    }

    private static double valueAt(List<Double> values, int index) {
        if (values == null || index < 0 || index >= values.size()) {
            return Double.NaN;
        }
        Double value = values.get(index);
        return value == null ? Double.NaN : value;
    }

    private static String money(double value) {
        return String.format(java.util.Locale.US, "%.2f", value);
    }

    private static String compact(long value) {
        if (value >= 1_000_000) {
            return String.format(java.util.Locale.US, "%.1fM", value / 1_000_000.0);
        }
        if (value >= 1_000) {
            return String.format(java.util.Locale.US, "%.1fK", value / 1_000.0);
        }
        return String.valueOf(value);
    }
}
