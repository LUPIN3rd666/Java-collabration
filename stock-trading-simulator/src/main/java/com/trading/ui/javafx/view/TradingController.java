package com.trading.ui.javafx.view;

import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.model.Order;
import com.trading.model.Side;
import com.trading.model.TraderKind;
import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.TradeFormValidator;
import com.trading.ui.javafx.model.TraderLabels;
import com.trading.ui.javafx.model.TraderOption;
import com.trading.ui.javafx.model.TradingPolicy;
import com.trading.ui.javafx.service.Dialogs;
import com.trading.ui.javafx.service.LogCategory;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Manual order entry. Only {@link TraderKind#MANUAL} desks may submit/cancel;
 * the backend still performs all price-band, cash and holdings validation.
 */
public final class TradingController {

    @FXML
    private ComboBox<TraderOption> traderCombo;
    @FXML
    private Label typeLabel;
    @FXML
    private Label permissionLabel;
    @FXML
    private Label bandLabel;
    @FXML
    private GridPane formGrid;
    @FXML
    private ComboBox<String> symbolCombo;
    @FXML
    private ComboBox<Side> sideCombo;
    @FXML
    private TextField priceField;
    @FXML
    private TextField quantityField;
    @FXML
    private Label validationLabel;
    @FXML
    private Button submitButton;
    @FXML
    private Button cancelButton;
    @FXML
    private TableView<Order> ordersTable;
    @FXML
    private Label orderCountLabel;

    private final ObservableList<Order> orders = FXCollections.observableArrayList();
    private AppContext context;
    private boolean syncingSelection;

    public void setContext(AppContext context) {
        this.context = context;
        traderCombo.getItems().setAll(context.getTraderOptions());
        symbolCombo.getItems().setAll(context.getSymbols());
        sideCombo.getItems().setAll(Side.values());

        if (!symbolCombo.getItems().isEmpty()) {
            symbolCombo.getSelectionModel().selectFirst();
        }
        sideCombo.getSelectionModel().select(Side.BUY);

        buildColumns();
        ordersTable.setItems(orders);
        ordersTable.setPlaceholder(new Label("暂无活跃挂单"));

        traderCombo.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (!syncingSelection && newValue != null) {
                context.selectTrader(newValue.getAgentId());
                refreshForm();
            }
        });
        context.selectedTraderIdProperty().addListener((observable, oldValue, newValue) -> {
            syncSelection();
            refreshForm();
        });
        ordersTable.getSelectionModel().selectedItemProperty()
                .addListener((observable, oldValue, newValue) -> updateCancelState());

        syncSelection();
        refreshForm();
    }

    public void update(MarketUiSnapshot snapshot) {
        refreshTraderOptions();

        // Iteration 7: the blotter shows every trader's resting orders. The
        // owner column makes the attribution explicit; cancellation is still
        // restricted to a MANUAL desk acting on its own order.
        List<Order> allActive = new ArrayList<>();
        for (List<Order> perTrader : snapshot.getActiveOrders().values()) {
            allActive.addAll(perTrader);
        }
        allActive.sort(Comparator.comparing(Order::getTraderId)
                .thenComparingLong(Order::getId));
        // The Order objects are mutable (partial fills change remaining/status),
        // so always replace the list; 2 Hz * a few dozen rows is negligible.
        orders.setAll(allActive);
        orderCountLabel.setText("全部活跃挂单: " + allActive.size());

        if (priceField.getText().isBlank() && symbolCombo.getValue() != null) {
            double price = snapshot.lastPrice(symbolCombo.getValue());
            if (price > 0) {
                priceField.setText(String.format(Locale.US, "%.2f", price));
            }
        }
        updateBand(snapshot);
        updateCancelState();
    }

    @FXML
    private void onTraderChanged() {
        TraderOption option = traderCombo.getValue();
        if (option != null) {
            context.selectTrader(option.getAgentId());
        }
        refreshForm();
    }

    @FXML
    private void onSubmit() {
        TraderOption option = context.getSelectedOption();
        if (option == null) {
            validationLabel.setText("请先选择交易员");
            return;
        }
        if (!TradingPolicy.canSubmit(option.getKind())) {
            validationLabel.setText("只有 MANUAL 交易员可以手动下单");
            return;
        }

        TradeFormValidator.ValidationResult result = TradeFormValidator.validate(
                option.getKind(), symbolCombo.getValue(), sideCombo.getValue(),
                priceField.getText(), quantityField.getText());
        if (!result.isValid()) {
            validationLabel.setText(result.getMessage());
            context.getLogService().warn(LogCategory.ERROR,
                    "下单校验失败: " + result.getMessage());
            return;
        }

        MatchingEngine engine = engine();
        if (engine == null) {
            validationLabel.setText("Market 尚未就绪");
            return;
        }

        submitButton.setDisable(true);
        String symbol = symbolCombo.getValue();
        Side side = sideCombo.getValue();
        context.getTasks().submit("manual-order",
                () -> engine.submitLimitOrder(option.getAgentId(), symbol, side,
                        result.getPrice(), result.getQuantity()),
                order -> {
                    submitButton.setDisable(!TradingPolicy.canSubmit(option.getKind()));
                    validationLabel.setText("已提交 #" + order.getId() + " " + order.getStatus());
                    context.getLogService().info(LogCategory.TRADE, String.format(Locale.ROOT,
                            "手动下单 %s %s %d @ %.2f -> #%d %s",
                            option.getAgentId(), side, result.getQuantity(), result.getPrice(),
                            order.getId(), order.getStatus()));
                    context.getEventBus().publish(new com.trading.ui.javafx.service.StatusMessageEvent(
                            "已提交 #" + order.getId() + " " + order.getStatus(), false));
                },
                error -> {
                    submitButton.setDisable(false);
                    String message = error instanceof TradingException
                            ? ((TradingException) error).getReason() + ": " + error.getMessage()
                            : error.getMessage();
                    validationLabel.setText(message);
                    context.getLogService().warn(LogCategory.ERROR, "下单被拒绝: " + message);
                    context.getEventBus().publish(new com.trading.ui.javafx.service.StatusMessageEvent(
                            "下单被拒绝: " + message, true));
                    Dialogs.warn(window(), "下单失败", message);
                });
    }

    @FXML
    private void onCancel() {
        Order selected = ordersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        TraderOption option = context.getSelectedOption();
        String owner = selected.getTraderId();
        if (option == null || !TradingPolicy.canCancel(option.getKind())
                || !owner.equals(option.getAgentId())) {
            Dialogs.warn(window(), "无权撤单",
                    "只能由 MANUAL 交易员撤销自己名下的挂单");
            return;
        }
        if (!Dialogs.confirm(window(), "撤销挂单",
                "确认撤销 #" + selected.getId() + " " + selected.getSymbol()
                        + " " + selected.getSide() + " " + selected.getRemainingQuantity()
                        + " @ " + String.format(Locale.US, "%.2f", selected.getPrice()) + "？")) {
            return;
        }

        MatchingEngine engine = engine();
        if (engine == null) {
            return;
        }
        context.getTasks().submit("cancel-order",
                () -> engine.cancelOrder(selected.getId(), owner),
                ignored -> {
                    context.getLogService().info(LogCategory.TRADE,
                            "已撤单 #" + selected.getId());
                    context.getEventBus().publish(new com.trading.ui.javafx.service.StatusMessageEvent(
                            "已撤单 #" + selected.getId(), false));
                },
                error -> {
                    context.getLogService().warn(LogCategory.ERROR,
                            "撤单失败: " + error.getMessage());
                    context.getEventBus().publish(new com.trading.ui.javafx.service.StatusMessageEvent(
                            "撤单失败: " + error.getMessage(), true));
                    Dialogs.warn(window(), "撤单失败", error.getMessage());
                });
    }

    private void buildColumns() {
        TableColumn<Order, String> owner = new TableColumn<>("交易员");
        owner.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().getTraderId()));

        TableColumn<Order, String> type = new TableColumn<>("角色");
        type.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                TraderLabels.kindLabel(kindOf(data.getValue().getTraderId()))));

        TableColumn<Order, Number> id = new TableColumn<>("订单号");
        id.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().getId()));

        TableColumn<Order, String> symbol = new TableColumn<>("标的");
        symbol.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().getSymbol()));

        TableColumn<Order, String> side = new TableColumn<>("方向");
        side.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().getSide().name()));

        TableColumn<Order, String> price = new TableColumn<>("价格");
        price.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                String.format(Locale.US, "%.2f", data.getValue().getPrice())));

        TableColumn<Order, Number> quantity = new TableColumn<>("数量");
        quantity.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getQuantity()));

        TableColumn<Order, Number> filled = new TableColumn<>("已成交");
        filled.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getFilledQuantity()));

        TableColumn<Order, Number> remaining = new TableColumn<>("剩余");
        remaining.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getRemainingQuantity()));

        TableColumn<Order, String> status = new TableColumn<>("状态");
        status.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().getStatus().name()));

        ordersTable.getColumns().setAll(List.of(owner, type, id, symbol, side, price,
                quantity, filled, remaining, status));
    }

    private void syncSelection() {
        String id = context.getSelectedTraderId();
        if (id == null) {
            return;
        }
        syncingSelection = true;
        try {
            for (TraderOption option : traderCombo.getItems()) {
                if (option.getAgentId().equals(id)) {
                    traderCombo.getSelectionModel().select(option);
                    break;
                }
            }
        } finally {
            syncingSelection = false;
        }
    }

    /**
     * Rebuilds the desk list when a new Run used a different trader pool.
     */
    private void refreshTraderOptions() {
        List<TraderOption> options = context.getTraderOptions();
        List<TraderOption> current = traderCombo.getItems();
        if (current.size() == options.size()) {
            boolean same = true;
            for (int i = 0; i < options.size(); i++) {
                if (!current.get(i).getAgentId().equals(options.get(i).getAgentId())) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return;
            }
        }

        String selected = context.getSelectedTraderId();
        syncingSelection = true;
        try {
            traderCombo.getItems().setAll(options);
            TraderOption match = options.stream()
                    .filter(option -> option.getAgentId().equals(selected))
                    .findFirst().orElse(null);
            if (match != null) {
                traderCombo.getSelectionModel().select(match);
            } else if (!options.isEmpty()) {
                traderCombo.getSelectionModel().selectFirst();
                context.selectTrader(options.get(0).getAgentId());
            }
        } finally {
            syncingSelection = false;
        }
        refreshForm();
    }

    private void refreshForm() {
        TraderOption option = context == null ? null : context.getSelectedOption();
        if (option == null) {
            typeLabel.setText("-");
            permissionLabel.setText("未选择交易员");
            formGrid.setDisable(true);
            submitButton.setDisable(true);
            cancelButton.setDisable(true);
            return;
        }

        TraderKind kind = option.getKind();
        typeLabel.setText(TraderLabels.kindLabel(kind) + " / " + option.getAgentId());
        permissionLabel.setText(TradingPolicy.permissionText(kind));
        boolean canTrade = TradingPolicy.canSubmit(kind);
        formGrid.setDisable(!canTrade);
        submitButton.setDisable(!canTrade);
        updateCancelState();
        if (!canTrade) {
            validationLabel.setText(kind == TraderKind.STRATEGY
                    ? "策略交易员由后端自动下单；请在右侧编辑策略参数"
                    : "LLM 交易员由后端异步决策；只能撤销自己的挂单");
        } else {
            validationLabel.setText("");
        }
    }

    private void updateCancelState() {
        TraderOption option = context == null ? null : context.getSelectedOption();
        Order selected = ordersTable.getSelectionModel().getSelectedItem();
        boolean canCancel = option != null
                && selected != null
                && selected.getTraderId().equals(option.getAgentId())
                && TradingPolicy.canCancel(option.getKind());
        cancelButton.setDisable(!canCancel);
    }

    private void updateBand(MarketUiSnapshot snapshot) {
        String symbol = symbolCombo.getValue();
        if (symbol == null) {
            bandLabel.setText("");
            return;
        }
        double preClose = snapshot.preClose(symbol);
        double last = snapshot.lastPrice(symbol);
        double change = preClose > 0 ? (last - preClose) / preClose * 100.0 : 0.0;
        bandLabel.setText(String.format(Locale.US,
                "最新 %.2f  昨收 %.2f  涨跌 %+.2f%%", last, preClose, change));
    }

    private MatchingEngine engine() {
        return context.getSessions().getMarket() == null ? null
                : context.getSessions().getMarket().getEngine();
    }

    private TraderKind kindOf(String agentId) {
        TraderOption option = context.getTraderOptions().stream()
                .filter(item -> item.getAgentId().equals(agentId))
                .findFirst().orElse(null);
        return option == null ? TraderKind.STRATEGY : option.getKind();
    }

    private Window window() {
        return traderCombo.getScene() == null ? null : traderCombo.getScene().getWindow();
    }
}
