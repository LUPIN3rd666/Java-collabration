package com.trading.ui.javafx.view;

import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.RunSession;
import com.trading.ui.javafx.data.TradeRecord;
import com.trading.ui.javafx.data.TradeRecordCsv;
import com.trading.ui.javafx.service.LogCategory;
import com.trading.ui.javafx.service.LogEntry;
import com.trading.ui.javafx.service.LogLevel;
import com.trading.ui.javafx.service.UiLogService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Right-rail panel with two tabs: the default trade blotter and the ordinary
 * run log.
 *
 * <p>Trades are collected by {@code MarketDataCollector} directly from the
 * execution callback, so they are never mixed into the normal log stream.</p>
 */
public final class LogController {

    private static final String ALL_SYMBOLS = "全部标的";
    private static final String ALL_AGENTS = "全部 Agent";
    private static final String ALL_DATES = "全部日期";

    @FXML
    private VBox root;
    @FXML
    private TabPane panelTabs;
    @FXML
    private TextField searchField;
    @FXML
    private ComboBox<String> levelCombo;
    @FXML
    private ComboBox<String> categoryCombo;

    @FXML
    private ComboBox<String> tradeSymbolCombo;
    @FXML
    private ComboBox<String> tradeAgentCombo;
    @FXML
    private ComboBox<String> tradeDateCombo;
    @FXML
    private Label tradeCountLabel;
    @FXML
    private TableView<TradeRecord> tradeTable;
    @FXML
    private Button exportTradesButton;
    @FXML
    private Button exportButton;
    @FXML
    private Button showLogButton;
    @FXML
    private ListView<LogEntry> logList;

    private final ObservableList<LogEntry> all = FXCollections.observableArrayList();
    private final ObservableList<TradeRecord> allTrades = FXCollections.observableArrayList();
    private FilteredList<LogEntry> filtered;
    private FilteredList<TradeRecord> filteredTrades;

    private AppContext context;
    private SplitPane hostSplit;
    private SplitPane mainSplit;
    private VBox logHost;
    private boolean strategyVisible = true;

    private String tradeSessionKey = "";
    private int lastTradeCount;

    public void setContext(AppContext context) {
        this.context = context;
        levelCombo.getItems().setAll("ALL", "INFO", "WARN", "ERROR");
        levelCombo.getSelectionModel().select("ALL");
        categoryCombo.getItems().setAll("ALL", "行情", "交易委托", "LLM交互", "报错", "系统");
        categoryCombo.getSelectionModel().select("ALL");

        filtered = new FilteredList<>(all, entry -> true);
        logList.setItems(filtered);
        logList.setPlaceholder(new Label("暂无日志"));
        logList.setCellFactory(list -> new LogCell());

        setupTradeTable();
        panelTabs.getSelectionModel().selectFirst();

        searchField.textProperty().addListener((o, a, b) -> applyFilter());
        levelCombo.valueProperty().addListener((o, a, b) -> applyFilter());
        categoryCombo.valueProperty().addListener((o, a, b) -> applyFilter());
        tradeSymbolCombo.valueProperty().addListener((o, a, b) -> applyTradeFilter());
        tradeAgentCombo.valueProperty().addListener((o, a, b) -> applyTradeFilter());
        tradeDateCombo.valueProperty().addListener((o, a, b) -> applyTradeFilter());
        exportButton.setOnAction(event -> onExport());
        exportTradesButton.setOnAction(event -> onExportTrades());
        showLogButton.setOnAction(event ->
                context.setLogVisible(!context.isLogVisible()));
        context.logVisibleProperty().addListener((o, a, b) -> applyVisibility(b));
        applyVisibility(context.isLogVisible());
    }

    private void setupTradeTable() {
        tradeSymbolCombo.getItems().setAll(ALL_SYMBOLS);
        tradeSymbolCombo.getItems().addAll(context.getSymbols());
        tradeSymbolCombo.getSelectionModel().selectFirst();

        tradeAgentCombo.getItems().setAll(ALL_AGENTS);
        tradeAgentCombo.getItems().addAll(context.getTraderOptions().stream()
                .map(option -> option.getAgentId()).toList());
        tradeAgentCombo.getSelectionModel().selectFirst();

        tradeDateCombo.getItems().setAll(ALL_DATES);
        tradeDateCombo.getSelectionModel().selectFirst();

        TableColumn<TradeRecord, String> symbolColumn = new TableColumn<>("标的");
        symbolColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getDisplaySymbol()));
        symbolColumn.setPrefWidth(130);

        TableColumn<TradeRecord, String> tickColumn = new TableColumn<>("Tick");
        tickColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(String.valueOf(cell.getValue().getTick())));
        tickColumn.setPrefWidth(55);

        TableColumn<TradeRecord, String> timeColumn = new TableColumn<>("成交时间");
        timeColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getTimeText()));
        timeColumn.setPrefWidth(145);

        TableColumn<TradeRecord, String> priceColumn = new TableColumn<>("成交价");
        priceColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                String.format(Locale.ROOT, "%.2f", cell.getValue().getPrice())));
        priceColumn.setPrefWidth(75);

        TableColumn<TradeRecord, String> quantityColumn = new TableColumn<>("成交量");
        quantityColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(String.valueOf(cell.getValue().getQuantity())));
        quantityColumn.setPrefWidth(70);

        TableColumn<TradeRecord, String> buyerColumn = new TableColumn<>("买方");
        buyerColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getBuyerId()));
        buyerColumn.setPrefWidth(85);

        TableColumn<TradeRecord, String> sellerColumn = new TableColumn<>("卖方");
        sellerColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getSellerId()));
        sellerColumn.setPrefWidth(85);

        tradeTable.getColumns().setAll(symbolColumn, tickColumn, timeColumn,
                priceColumn, quantityColumn, buyerColumn, sellerColumn);
        tradeTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        filteredTrades = new FilteredList<>(allTrades, record -> true);
        tradeTable.setItems(filteredTrades);
        tradeTable.setPlaceholder(new Label("暂无成交记录"));
    }

    /**
     * Connects the log panel to the vertical SplitPane so it can be collapsed
     * without discarding its buffered data.
     */
    public void bindLogHost(SplitPane split, VBox host) {
        bindLogHost(split, host, null);
    }

    public void bindLogHost(SplitPane split, VBox host, SplitPane mainSplit) {
        this.hostSplit = split;
        this.logHost = host;
        this.mainSplit = mainSplit;
        applyVisibility(context == null || context.isLogVisible());
    }

    /**
     * Keeps the split divider sensible when the strategy panel appears or
     * disappears. Repeated calls with the same value do not override a manual
     * divider drag.
     */
    public void setStrategyVisible(boolean visible) {
        if (strategyVisible == visible) {
            return;
        }
        strategyVisible = visible;
        applyVisibility(context == null || context.isLogVisible());
    }

    private void applyVisibility(boolean visible) {
        root.setVisible(visible);
        root.setManaged(visible);
        if (logHost != null) {
            logHost.setVisible(visible);
            logHost.setManaged(visible);
        }
        if (hostSplit != null && hostSplit.getItems().size() >= 2) {
            if (!visible) {
                hostSplit.setDividerPositions(1.0);
            } else if (strategyVisible) {
                hostSplit.setDividerPositions(0.42);
            } else {
                hostSplit.setDividerPositions(0.0);
            }
        }
        boolean rightRailVisible = visible || strategyVisible;
        if (hostSplit != null) {
            hostSplit.setVisible(rightRailVisible);
            hostSplit.setManaged(rightRailVisible);
        }
        if (mainSplit != null) {
            mainSplit.setDividerPositions(rightRailVisible ? 0.74 : 1.0);
        }
        if (showLogButton != null) {
            showLogButton.setText(visible ? "隐藏" : "显示");
        }
    }

    /**
     * @return the root VBox so the parent can make the log fill the rail
     */
    public VBox getRoot() {
        return root;
    }

    /**
     * Called by the main 200 ms refresh tick; never by the backend thread.
     */
    public void drain(UiLogService service) {
        List<LogEntry> drained = service.drain();
        if (drained.isEmpty()) {
            return;
        }
        all.addAll(drained);
        while (all.size() > UiLogService.MAX_HISTORY) {
            all.remove(0);
        }
        if (!filtered.isEmpty()) {
            logList.scrollTo(filtered.size() - 1);
        }
    }

    /**
     * Pulls executions from the current session's collector. Runs on the FX
     * thread at the same 200 ms cadence as the log drain.
     */
    public void refreshTrades(AppContext appContext) {
        if (appContext == null) {
            return;
        }
        RunSession session = appContext.getSessions().getSession();
        if (session == null) {
            if (!allTrades.isEmpty()) {
                allTrades.clear();
                tradeSessionKey = "";
                lastTradeCount = 0;
                refreshDateOptions();
                tradeCountLabel.setText("共 0 条");
            }
            return;
        }
        String key = session.getTraceId();
        List<TradeRecord> snapshot = session.getCollector().tradeRecords();
        if (!key.equals(tradeSessionKey) || snapshot.size() < lastTradeCount) {
            allTrades.clear();
            tradeSessionKey = key;
            lastTradeCount = 0;
            refreshDateOptions();
        }
        if (snapshot.size() > lastTradeCount) {
            allTrades.addAll(snapshot.subList(lastTradeCount, snapshot.size()));
            lastTradeCount = snapshot.size();
            appendTradeFilterOptions();
            refreshDateOptions();
            applyTradeFilter();
            if (!filteredTrades.isEmpty()) {
                tradeTable.scrollTo(filteredTrades.size() - 1);
            }
        }
        tradeCountLabel.setText("共 " + allTrades.size() + " 条");
    }

    private void refreshDateOptions() {
        String selected = tradeDateCombo.getValue();
        Set<String> dates = new LinkedHashSet<>();
        for (TradeRecord record : allTrades) {
            dates.add(record.getDate().toString());
        }
        List<String> items = new ArrayList<>();
        items.add(ALL_DATES);
        items.addAll(dates);
        if (!items.equals(tradeDateCombo.getItems())) {
            tradeDateCombo.getItems().setAll(items);
            tradeDateCombo.setValue(selected != null && items.contains(selected)
                    ? selected : ALL_DATES);
        }
    }

    /**
     * Keeps the agent filter usable after a pool change/new run: any buyer or
     * seller seen in the blotter is added even if it was not in the start-up
     * option snapshot.
     */
    private void appendTradeFilterOptions() {
        Set<String> symbols = new LinkedHashSet<>(tradeSymbolCombo.getItems());
        Set<String> agents = new LinkedHashSet<>(tradeAgentCombo.getItems());
        for (TradeRecord record : allTrades) {
            if (symbols.add(record.getSymbol())) {
                tradeSymbolCombo.getItems().add(record.getSymbol());
            }
            if (agents.add(record.getBuyerId())) {
                tradeAgentCombo.getItems().add(record.getBuyerId());
            }
            if (agents.add(record.getSellerId())) {
                tradeAgentCombo.getItems().add(record.getSellerId());
            }
        }
    }

    @FXML
    private void onExport() {
        Window owner = logList.getScene() == null ? null : logList.getScene().getWindow();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("导出日志");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Log files", "*.log", "*.txt"));
        chooser.setInitialFileName("gui-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + ".log");
        File file = chooser.showSaveDialog(owner);
        if (file == null) {
            return;
        }
        try {
            UiLogService.export(file.toPath(), List.copyOf(filtered));
            context.getLogService().info("日志已导出: " + file.getAbsolutePath());
        } catch (Exception e) {
            context.getLogService().error("日志导出失败", e);
        }
    }

    @FXML
    private void onExportTrades() {
        Window owner = tradeTable.getScene() == null ? null : tradeTable.getScene().getWindow();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("导出成交记录 CSV");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("CSV files", "*.csv"));
        chooser.setInitialFileName("trades-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + ".csv");
        File file = chooser.showSaveDialog(owner);
        if (file == null) {
            return;
        }
        try {
            TradeRecordCsv.export(file.toPath(), List.copyOf(filteredTrades));
            context.getLogService().info(LogCategory.TRADE,
                    "成交记录已导出: " + file.getAbsolutePath()
                            + " (" + filteredTrades.size() + " 条)");
        } catch (Exception e) {
            context.getLogService().error("成交记录导出失败", e);
        }
    }

    private void applyFilter() {
        if (filtered == null) {
            return;
        }
        String query = searchField.getText() == null ? ""
                : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String level = levelCombo.getValue();
        String category = categoryCombo.getValue();
        filtered.setPredicate(entry -> {
            boolean levelOk = level == null || "ALL".equals(level)
                    || entry.getLevel() == LogLevel.valueOf(level);
            boolean categoryOk = category == null || "ALL".equals(category)
                    || entry.getCategory().getLabel().equals(category);
            boolean textOk = query.isEmpty()
                    || entry.format().toLowerCase(Locale.ROOT).contains(query);
            return levelOk && categoryOk && textOk;
        });
    }

    private void applyTradeFilter() {
        if (filteredTrades == null) {
            return;
        }
        String symbol = tradeSymbolCombo.getValue();
        String agent = tradeAgentCombo.getValue();
        String date = tradeDateCombo.getValue();
        filteredTrades.setPredicate(record -> {
            boolean symbolOk = symbol == null || ALL_SYMBOLS.equals(symbol)
                    || record.getSymbol().equals(symbol);
            boolean agentOk = agent == null || ALL_AGENTS.equals(agent)
                    || record.involves(agent);
            boolean dateOk = date == null || ALL_DATES.equals(date)
                    || record.getDate().toString().equals(date);
            return symbolOk && agentOk && dateOk;
        });
    }

    private static final class LogCell extends ListCell<LogEntry> {

        @Override
        protected void updateItem(LogEntry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setText(null);
                setStyle("");
                return;
            }
            setText(entry.format());
            setStyle(switch (entry.getLevel()) {
                case INFO -> "-fx-text-fill: #c9d1d9;";
                case WARN -> "-fx-text-fill: #ffb74d;";
                case ERROR -> "-fx-text-fill: #ef5350;";
            });
        }
    }
}
