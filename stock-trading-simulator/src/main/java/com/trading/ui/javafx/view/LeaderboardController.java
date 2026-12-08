package com.trading.ui.javafx.view;

import com.trading.model.TraderKind;
import com.trading.model.TraderType;
import com.trading.simulation.Agent;
import com.trading.simulation.LeaderboardRow;
import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.LeaderboardFilterModel;
import com.trading.ui.javafx.model.TraderLabels;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.fxml.FXML;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import java.util.List;
import java.util.Locale;

/**
 * Ranking table with multi-select trader-kind filtering and header sorting.
 */
public final class LeaderboardController {

    @FXML
    private CheckBox manualFilter;
    @FXML
    private CheckBox strategyFilter;
    @FXML
    private CheckBox llmFilter;
    @FXML
    private Label countLabel;
    @FXML
    private TableView<LeaderboardRow> table;

    private final ObservableList<LeaderboardRow> source = FXCollections.observableArrayList();
    private final LeaderboardFilterModel filterModel = new LeaderboardFilterModel();
    private FilteredList<LeaderboardRow> filtered;

    public void setContext(AppContext context) {
        manualFilter.setSelected(true);
        strategyFilter.setSelected(true);
        llmFilter.setSelected(true);
        manualFilter.selectedProperty().addListener((o, a, b) -> applyFilters());
        strategyFilter.selectedProperty().addListener((o, a, b) -> applyFilters());
        llmFilter.selectedProperty().addListener((o, a, b) -> applyFilters());

        filtered = new FilteredList<>(source, filterModel::test);
        SortedList<LeaderboardRow> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        table.setPlaceholder(new Label("暂无排行榜数据"));

        buildColumns();
        applyFilters();
    }

    public void update(MarketUiSnapshot snapshot) {
        List<LeaderboardRow> rows = snapshot.getLeaderboard();
        if (!sameRows(rows)) {
            source.setAll(rows);
        }
        countLabel.setText("显示 " + filtered.size() + " / " + source.size() + " 个交易员");
    }

    private void applyFilters() {
        filterModel.setSelected(java.util.EnumSet.noneOf(TraderKind.class));
        if (manualFilter.isSelected()) {
            filterModel.select(TraderKind.MANUAL, true);
        }
        if (strategyFilter.isSelected()) {
            filterModel.select(TraderKind.STRATEGY, true);
        }
        if (llmFilter.isSelected()) {
            filterModel.select(TraderKind.LLM, true);
        }
        if (filtered != null) {
            filtered.setPredicate(filterModel::test);
            countLabel.setText("显示 " + filtered.size() + " / " + source.size() + " 个交易员");
        }
    }

    private boolean sameRows(List<LeaderboardRow> rows) {
        if (rows.size() != source.size()) {
            return false;
        }
        for (int i = 0; i < rows.size(); i++) {
            LeaderboardRow old = source.get(i);
            LeaderboardRow now = rows.get(i);
            if (!old.getAgentId().equals(now.getAgentId())
                    || old.getTraderKind() != now.getTraderKind()
                    || Double.compare(old.getEquity(), now.getEquity()) != 0
                    || Double.compare(old.getReturnPercent(), now.getReturnPercent()) != 0
                    || Double.compare(old.getExcessReturnPercent(),
                    now.getExcessReturnPercent()) != 0
                    || old.getFillCount() != now.getFillCount()
                    || old.getAgentStatus() != now.getAgentStatus()) {
                return false;
            }
        }
        return true;
    }

    private void buildColumns() {
        TableColumn<LeaderboardRow, Number> rank = new TableColumn<>("#");
        rank.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().getRank()));
        rank.setPrefWidth(46);

        TableColumn<LeaderboardRow, String> name = new TableColumn<>("交易员");
        name.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                TraderLabels.displayName(data.getValue().getAgentId(),
                        data.getValue().getTraderKind(), data.getValue().getStrategyName())));
        name.setPrefWidth(210);

        TableColumn<LeaderboardRow, String> kind = new TableColumn<>("角色");
        kind.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                TraderLabels.kindLabel(data.getValue().getTraderKind())));
        kind.setPrefWidth(60);

        // Iteration-7 experiment column: MANUAL / RANDOM / MOMENTUM /
        // MEAN_REVERSION / GRID / RSI / LLM. The value is the exact enum name so
        // the table is directly comparable with the experiment report.
        TableColumn<LeaderboardRow, String> traderType = new TableColumn<>("交易员类型");
        traderType.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                TraderType.from(data.getValue().getTraderKind(),
                        data.getValue().getStrategyName()).name()));
        traderType.setPrefWidth(120);

        TableColumn<LeaderboardRow, Number> equity = new TableColumn<>("净值");
        equity.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getEquity()));
        equity.setCellFactory(column -> new NumericCell(2));
        equity.setPrefWidth(120);

        TableColumn<LeaderboardRow, Number> ret = new TableColumn<>("收益率");
        ret.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getReturnPercent()));
        ret.setCellFactory(column -> new PercentCell());
        ret.setPrefWidth(90);

        TableColumn<LeaderboardRow, Number> benchmark = new TableColumn<>("基准");
        benchmark.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getBenchmarkReturnPercent()));
        benchmark.setCellFactory(column -> new PercentCell());
        benchmark.setPrefWidth(90);

        TableColumn<LeaderboardRow, Number> excess = new TableColumn<>("超额收益");
        excess.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getExcessReturnPercent()));
        excess.setCellFactory(column -> new PercentCell());
        excess.setPrefWidth(100);

        TableColumn<LeaderboardRow, Number> fills = new TableColumn<>("成交笔数");
        fills.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getFillCount()));
        fills.setCellFactory(column -> new FilledCell());
        fills.setPrefWidth(90);

        TableColumn<LeaderboardRow, Number> turnover = new TableColumn<>("换手率");
        turnover.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getTurnoverRate()));
        turnover.setCellFactory(column -> new NumericCell(2));
        turnover.setPrefWidth(90);

        TableColumn<LeaderboardRow, Number> drawdown = new TableColumn<>("最大回撤");
        drawdown.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getMaxDrawdown()));
        drawdown.setCellFactory(column -> new PercentCell());
        drawdown.setPrefWidth(90);

        TableColumn<LeaderboardRow, Number> sharpe = new TableColumn<>("夏普");
        sharpe.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(
                data.getValue().getSharpeRatio()));
        sharpe.setCellFactory(column -> new NumericCell(3));
        sharpe.setPrefWidth(80);

        TableColumn<LeaderboardRow, String> status = new TableColumn<>("状态");
        status.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().getAgentStatus() == Agent.Status.HALTED
                        ? "熔断"
                        : data.getValue().isTraded() ? "正常" : "未交易"));
        status.setPrefWidth(70);

        table.getColumns().setAll(List.of(rank, name, kind, traderType, equity, ret,
                benchmark, excess, fills, turnover, drawdown, sharpe, status));
    }

    private static final class NumericCell extends javafx.scene.control.TableCell<LeaderboardRow, Number> {
        private final int decimals;

        private NumericCell(int decimals) {
            this.decimals = decimals;
        }

        @Override
        protected void updateItem(Number item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null
                    : String.format(Locale.US, "%." + decimals + "f", item.doubleValue()));
        }
    }

    private static final class FilledCell extends javafx.scene.control.TableCell<LeaderboardRow, Number> {
        @Override
        protected void updateItem(Number item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null || item.intValue() <= 0) {
                setText(empty ? null : "未交易");
                setStyle(empty ? "" : "-fx-text-fill: #8a8f98;");
            } else {
                setText(String.valueOf(item.intValue()));
                setStyle("");
            }
        }
    }

    private static final class PercentCell extends javafx.scene.control.TableCell<LeaderboardRow, Number> {
        @Override
        protected void updateItem(Number item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setStyle("");
            } else {
                double value = item.doubleValue();
                setText(String.format(Locale.US, "%.2f%%", value));
                setStyle(value >= 0 ? "-fx-text-fill: #ef5350;" : "-fx-text-fill: #26a69a;");
            }
        }
    }
}
