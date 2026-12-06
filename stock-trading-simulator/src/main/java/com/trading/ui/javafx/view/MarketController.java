package com.trading.ui.javafx.view;

import com.trading.model.MarketDepth;
import com.trading.ui.chart.ChartGeometry;
import com.trading.ui.chart.ChartPeriod;
import com.trading.ui.chart.ChartRenderer;
import com.trading.ui.chart.ChartSnapshot;
import com.trading.ui.chart.ChartTheme;
import com.trading.ui.chart.ChartType;
import com.trading.ui.chart.LineSnapshot;
import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import javafx.fxml.FXML;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Market view: price/main chart, volume, MACD, equity and depth.
 *
 * <p>All aggregation/indicator math runs in the data layer on the simulation
 * thread; this controller selects the viewport, toggles indicators and draws
 * inside the shared 200 ms refresh tick.</p>
 */
public final class MarketController {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm");

    @FXML
    private ComboBox<String> symbolCombo;
    @FXML
    private ComboBox<ChartPeriod> periodCombo;
    @FXML
    private Button lineButton;
    @FXML
    private Button candleButton;
    @FXML
    private Label priceLabel;
    @FXML
    private Label changeLabel;
    @FXML
    private Label bandLabel;
    @FXML
    private Label marketTitleLabel;
    @FXML
    private Label volumeTitleLabel;
    @FXML
    private Label macdTitleLabel;
    @FXML
    private Label equityTitleLabel;
    @FXML
    private Label tooltipLabel;
    @FXML
    private CheckBox ma5Check;
    @FXML
    private CheckBox ma10Check;
    @FXML
    private CheckBox ma20Check;
    @FXML
    private CheckBox macdCheck;
    @FXML
    private ComboBox<String> equityTraderCombo;
    @FXML
    private StackPane pricePane;
    @FXML
    private StackPane volumePane;
    @FXML
    private StackPane macdPane;
    @FXML
    private StackPane equityPane;
    @FXML
    private StackPane depthPane;
    @FXML
    private VBox macdSection;
    @FXML
    private Canvas priceCanvas;
    @FXML
    private Canvas volumeCanvas;
    @FXML
    private Canvas macdCanvas;
    @FXML
    private Canvas equityCanvas;
    @FXML
    private Canvas depthCanvas;
    @FXML
    private Button volumeToggleButton;
    @FXML
    private Button macdToggleButton;
    @FXML
    private Button equityToggleButton;

    private final ChartRenderer renderer = new ChartRenderer(ChartTheme.dark());
    private AppContext context;
    private MarketUiSnapshot latest;
    private ChartType chartType = ChartType.CANDLE;

    private double crosshairX = -1;
    private double crosshairY = -1;
    private boolean crosshairVisible;

    private int viewStart;
    private int viewEnd;
    private boolean autoFollow = true;

    private double dragStartX;
    private int dragStartViewStart;
    private int dragStartViewEnd;
    private boolean dragging;

    private boolean volumeCollapsed;
    private boolean macdCollapsed;
    private boolean equityCollapsed;

    public void setContext(AppContext context) {
        this.context = context;
        symbolCombo.getItems().setAll(context.getSymbols());
        if (!symbolCombo.getItems().isEmpty()) {
            symbolCombo.getSelectionModel().selectFirst();
        }
        periodCombo.getItems().setAll(java.util.Arrays.stream(ChartPeriod.values())
                .filter(period -> period.isAvailable(context.getClock().getTickMinutes()))
                .toList());
        if (periodCombo.getItems().contains(ChartPeriod.MINUTE_5)) {
            periodCombo.getSelectionModel().select(ChartPeriod.MINUTE_5);
        } else if (periodCombo.getItems().contains(ChartPeriod.MINUTE_1)) {
            periodCombo.getSelectionModel().select(ChartPeriod.MINUTE_1);
        } else {
            periodCombo.getSelectionModel().selectFirst();
        }

        chartType = ChartType.CANDLE;
        updateChartButtons();

        equityTraderCombo.getItems().setAll(context.getTraderOptions().stream()
                .map(option -> option.getAgentId()).toList());
        if (context.getSelectedTraderId() != null) {
            equityTraderCombo.getSelectionModel().select(context.getSelectedTraderId());
        } else if (!equityTraderCombo.getItems().isEmpty()) {
            equityTraderCombo.getSelectionModel().selectFirst();
        }

        ma5Check.setSelected(true);
        ma10Check.setSelected(true);
        ma20Check.setSelected(true);
        macdCheck.setSelected(false);
        macdSection.setVisible(false);
        macdSection.setManaged(false);
        macdToggleButton.setDisable(true);

        symbolCombo.valueProperty().addListener((o, a, b) -> resetViewport());
        periodCombo.valueProperty().addListener((o, a, b) -> resetViewport());
        ma5Check.selectedProperty().addListener((o, a, b) -> redraw());
        ma10Check.selectedProperty().addListener((o, a, b) -> redraw());
        ma20Check.selectedProperty().addListener((o, a, b) -> redraw());
        macdCheck.selectedProperty().addListener((o, a, b) -> applyMacdVisibility());
        equityTraderCombo.valueProperty().addListener((o, a, b) -> redraw());
        context.selectedTraderIdProperty().addListener((o, a, b) -> {
            if (equityTraderCombo.getSelectionModel().getSelectedItem() == null) {
                equityTraderCombo.getSelectionModel().select(b);
            }
        });
        context.getSessions().stateProperty().addListener((o, a, b) -> {
            if (b != com.trading.ui.javafx.service.RunState.RUNNING
                    || a != com.trading.ui.javafx.service.RunState.RUNNING) {
                resetViewport();
            }
        });

        priceCanvas.setManaged(false);
        volumeCanvas.setManaged(false);
        macdCanvas.setManaged(false);
        equityCanvas.setManaged(false);
        depthCanvas.setManaged(false);

        priceCanvas.widthProperty().bind(pricePane.widthProperty());
        priceCanvas.heightProperty().bind(pricePane.heightProperty());
        volumeCanvas.widthProperty().bind(volumePane.widthProperty());
        volumeCanvas.heightProperty().bind(volumePane.heightProperty());
        macdCanvas.widthProperty().bind(macdPane.widthProperty());
        macdCanvas.heightProperty().bind(macdPane.heightProperty());
        equityCanvas.widthProperty().bind(equityPane.widthProperty());
        equityCanvas.heightProperty().bind(equityPane.heightProperty());
        depthCanvas.widthProperty().bind(depthPane.widthProperty());
        depthCanvas.heightProperty().bind(depthPane.heightProperty());

        priceCanvas.setOnMouseMoved(this::onMouseMoved);
        priceCanvas.setOnMouseExited(this::onMouseExited);
        priceCanvas.setOnScroll(this::onScroll);
        priceCanvas.setOnMousePressed(this::onMousePressed);
        priceCanvas.setOnMouseDragged(this::onMouseDragged);
        priceCanvas.setOnMouseReleased(this::onMouseReleased);
        priceCanvas.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                resetViewport();
            }
        });
        priceCanvas.setCursor(Cursor.CROSSHAIR);
    }

    private void refreshEquityTraders() {
        java.util.List<String> ids = context.getTraderOptions().stream()
                .map(option -> option.getAgentId())
                .toList();
        if (ids.equals(equityTraderCombo.getItems())) {
            return;
        }
        String selected = equityTraderCombo.getValue();
        equityTraderCombo.getItems().setAll(ids);
        if (selected != null && ids.contains(selected)) {
            equityTraderCombo.getSelectionModel().select(selected);
        } else if (!ids.isEmpty()) {
            equityTraderCombo.getSelectionModel().selectFirst();
        }
    }

    public void update(MarketUiSnapshot snapshot) {
        refreshEquityTraders();
        this.latest = snapshot;
        String symbol = symbolCombo.getValue();
        if (symbol != null) {
            double last = snapshot.lastPrice(symbol);
            double preClose = snapshot.preClose(symbol);
            double change = preClose > 0 ? (last - preClose) / preClose * 100.0 : 0.0;
            priceLabel.setText(String.format(Locale.US, "%s  %.2f", symbol, last));
            changeLabel.setText(String.format(Locale.US, "%+.2f%%", change));
            changeLabel.setStyle(change >= 0
                    ? "-fx-text-fill: #ef5350;" : "-fx-text-fill: #26a69a;");
            bandLabel.setText(String.format(Locale.US, "昨收 %.2f", preClose));
        }
        render();
    }

    @FXML
    private void onShowLine() {
        selectChart(ChartType.LINE);
    }

    @FXML
    private void onShowCandle() {
        selectChart(ChartType.CANDLE);
    }

    /**
     * Direct mode switch. Clicking the already-active button is a no-op; the
     * two buttons no longer share a toggle group that could flip the mode off.
     */
    private void selectChart(ChartType type) {
        if (chartType == type) {
            return;
        }
        chartType = type;
        updateChartButtons();
        redraw();
    }

    private void updateChartButtons() {
        styleChartButton(lineButton, chartType == ChartType.LINE);
        styleChartButton(candleButton, chartType == ChartType.CANDLE);
    }

    private static void styleChartButton(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.setStyle(active ? "-fx-font-weight: bold;" : "");
    }

    private void render() {
        if (latest == null || priceCanvas.getWidth() <= 0 || priceCanvas.getHeight() <= 0) {
            return;
        }
        String symbol = symbolCombo.getValue();
        ChartPeriod period = periodCombo.getValue();
        if (symbol == null || period == null) {
            return;
        }
        ChartSnapshot priceChart = latest.priceChart(symbol, period);
        if (priceChart.isEmpty()) {
            renderer.renderPrice(priceCanvas.getGraphicsContext2D(),
                    priceCanvas.getWidth(), priceCanvas.getHeight(), priceChart,
                    chartType, 1, 2, false, false, false, -1, -1);
            return;
        }

        if (autoFollow || viewStart <= 0 || viewEnd <= viewStart) {
            viewStart = priceChart.getFirstTick();
            viewEnd = priceChart.getLastTick();
        } else {
            viewStart = Math.max(priceChart.getFirstTick(), viewStart);
            viewEnd = Math.min(priceChart.getLastTick(), viewEnd);
            if (viewEnd <= viewStart) {
                viewStart = priceChart.getFirstTick();
                viewEnd = priceChart.getLastTick();
            }
        }

        ChartType type = chartType;
        renderer.renderPrice(priceCanvas.getGraphicsContext2D(),
                priceCanvas.getWidth(), priceCanvas.getHeight(), priceChart, type,
                viewStart, viewEnd,
                ma5Check.isSelected(), ma10Check.isSelected(), ma20Check.isSelected(),
                crosshairX, crosshairY);

        if (!volumeCollapsed) {
            renderer.renderVolume(volumeCanvas.getGraphicsContext2D(),
                    volumeCanvas.getWidth(), volumeCanvas.getHeight(), priceChart,
                    viewStart, viewEnd, crosshairX);
        }
        if (macdCheck.isSelected() && !macdCollapsed) {
            renderer.renderMacd(macdCanvas.getGraphicsContext2D(),
                    macdCanvas.getWidth(), macdCanvas.getHeight(), priceChart,
                    viewStart, viewEnd, crosshairX);
        }
        if (!equityCollapsed) {
            String traderId = equityTraderCombo.getValue();
            LineSnapshot equity = traderId == null
                    ? LineSnapshot.empty(period)
                    : latest.equityChart(traderId, period);
            renderer.renderEquity(equityCanvas.getGraphicsContext2D(),
                    equityCanvas.getWidth(), equityCanvas.getHeight(), equity,
                    viewStart, viewEnd, crosshairX);
        }

        MarketDepth depth = latest.depth(symbol);
        renderer.renderDepth(depthCanvas.getGraphicsContext2D(),
                depthCanvas.getWidth(), depthCanvas.getHeight(), depth,
                latest.preClose(symbol));

        updateTitles(priceChart);
        updateTooltip(priceChart);
    }

    private void updateTitles(ChartSnapshot priceChart) {
        String symbol = symbolCombo.getValue();
        ChartPeriod period = periodCombo.getValue();
        String type = chartType == ChartType.CANDLE ? "K线" : "分时";
        marketTitleLabel.setText("行情主图  ·  " + symbol + "  ·  " + period + "  ·  " + type);
        volumeTitleLabel.setText("成交量 VOL  ·  " + symbol + "  ·  " + period);
        macdTitleLabel.setText("MACD  ·  DIF / DEA / HIST  ·  " + symbol);
        equityTitleLabel.setText("Agent 资产净值");
    }

    private void updateTooltip(ChartSnapshot chart) {
        if (!crosshairVisible || chart.isEmpty() || priceCanvas.getWidth() <= 0) {
            tooltipLabel.setVisible(false);
            return;
        }
        ChartGeometry geometry = ChartRenderer.priceGeometry(
                priceCanvas.getWidth(), priceCanvas.getHeight(), chart, viewStart, viewEnd);
        int tick = geometry.tickAtX(crosshairX);
        com.trading.ui.chart.Candle nearest = null;
        for (com.trading.ui.chart.Candle bar : chart.getBars()) {
            if (bar.getEndTick() < viewStart || bar.getStartTick() > viewEnd) {
                continue;
            }
            if (nearest == null || Math.abs(bar.getEndTick() - tick)
                    < Math.abs(nearest.getEndTick() - tick)) {
                nearest = bar;
            }
        }
        if (nearest == null) {
            tooltipLabel.setVisible(false);
            return;
        }
        tooltipLabel.setText(String.format(Locale.US,
                "%s  O %.2f  H %.2f%nL %.2f  C %.2f  V %d",
                nearest.getTime().format(TIME), nearest.getOpen(), nearest.getHigh(),
                nearest.getLow(), nearest.getClose(), nearest.getVolume()));
        tooltipLabel.setVisible(true);

        double labelWidth = 200;
        double x = Math.min(Math.max(8, crosshairX + 14),
                priceCanvas.getWidth() - labelWidth - 8);
        double y = Math.min(Math.max(8, crosshairY + 14),
                priceCanvas.getHeight() - 70);
        tooltipLabel.setPrefWidth(labelWidth);
        tooltipLabel.setTranslateX(x);
        tooltipLabel.setTranslateY(y);
    }

    private void onMouseMoved(MouseEvent event) {
        crosshairX = event.getX();
        crosshairY = event.getY();
        crosshairVisible = true;
    }

    private void onMouseExited(MouseEvent event) {
        crosshairVisible = false;
        crosshairX = -1;
        crosshairY = -1;
        tooltipLabel.setVisible(false);
    }

    private void onScroll(ScrollEvent event) {
        ChartSnapshot chart = currentChart();
        if (chart == null || chart.isEmpty()) {
            return;
        }
        double plotLeft = 58.0;
        double plotWidth = Math.max(1, priceCanvas.getWidth() - 72);
        int span = Math.max(1, viewEnd - viewStart);
        int dataSpan = Math.max(1, chart.getLastTick() - chart.getFirstTick());
        double ratio = Math.max(0.0, Math.min(1.0,
                (event.getX() - plotLeft) / plotWidth));
        int mouseTick = viewStart + (int) Math.round(ratio * span);
        double factor = event.getDeltaY() > 0 ? 0.80 : 1.25;
        int newSpan = (int) Math.round(span * factor);
        newSpan = Math.max(5, Math.min(dataSpan, newSpan));
        int anchorOffset = mouseTick - viewStart;
        int newStart = mouseTick - (int) Math.round(anchorOffset * (double) newSpan / span);
        newStart = Math.max(chart.getFirstTick(), Math.min(newStart,
                chart.getLastTick() - newSpan));
        viewStart = newStart;
        viewEnd = Math.min(chart.getLastTick(), newStart + newSpan);
        autoFollow = false;
        event.consume();
    }

    private void onMousePressed(MouseEvent event) {
        dragging = true;
        dragStartX = event.getX();
        dragStartViewStart = viewStart;
        dragStartViewEnd = viewEnd;
        priceCanvas.setCursor(Cursor.CLOSED_HAND);
    }

    private void onMouseDragged(MouseEvent event) {
        if (!dragging) {
            return;
        }
        ChartSnapshot chart = currentChart();
        if (chart == null || chart.isEmpty()) {
            return;
        }
        double plotWidth = Math.max(1, priceCanvas.getWidth() - 72);
        int span = Math.max(1, dragStartViewEnd - dragStartViewStart);
        double ticksPerPixel = (double) span / plotWidth;
        int delta = (int) Math.round((dragStartX - event.getX()) * ticksPerPixel);
        int newStart = dragStartViewStart + delta;
        newStart = Math.max(chart.getFirstTick(), Math.min(newStart,
                chart.getLastTick() - span));
        viewStart = newStart;
        viewEnd = newStart + span;
        autoFollow = false;
    }

    private void onMouseReleased(MouseEvent event) {
        dragging = false;
        priceCanvas.setCursor(Cursor.CROSSHAIR);
    }

    @FXML
    private void onToggleVolume() {
        volumeCollapsed = !volumeCollapsed;
        volumePane.setVisible(!volumeCollapsed);
        volumePane.setManaged(!volumeCollapsed);
        volumeToggleButton.setText(volumeCollapsed ? "展开" : "收起");
    }

    @FXML
    private void onToggleMacd() {
        macdCollapsed = !macdCollapsed;
        macdPane.setVisible(!macdCollapsed);
        macdPane.setManaged(!macdCollapsed);
        macdToggleButton.setText(macdCollapsed ? "展开" : "收起");
    }

    @FXML
    private void onToggleEquity() {
        equityCollapsed = !equityCollapsed;
        equityPane.setVisible(!equityCollapsed);
        equityPane.setManaged(!equityCollapsed);
        equityToggleButton.setText(equityCollapsed ? "展开" : "收起");
    }

    private void applyMacdVisibility() {
        boolean on = macdCheck.isSelected();
        macdSection.setVisible(on);
        macdSection.setManaged(on);
        macdToggleButton.setDisable(!on);
        if (!on) {
            macdCollapsed = false;
            macdPane.setVisible(true);
            macdPane.setManaged(true);
            macdToggleButton.setText("收起");
        }
    }

    private void resetViewport() {
        autoFollow = true;
        viewStart = 0;
        viewEnd = 0;
    }

    private void redraw() {
        render();
    }

    private ChartSnapshot currentChart() {
        if (latest == null) {
            return null;
        }
        String symbol = symbolCombo.getValue();
        ChartPeriod period = periodCombo.getValue();
        if (symbol == null || period == null) {
            return null;
        }
        return latest.priceChart(symbol, period);
    }
}
