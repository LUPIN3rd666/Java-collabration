package com.example.trading.ui;

import com.example.trading.model.Side;
import com.example.trading.model.StockInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.*;

public class MainView {

    private final MainController controller;

    public MainView(MainController controller) {
        this.controller = controller;
    }

    public Scene build() {
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(10));

        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(0, 0, 10, 0));

        Button startBtn = new Button("▶ 开始");
        Button stopBtn  = new Button("■ 停止");
        Button newUserBtn = new Button("+ 新建用户");
        Button contestBtn = new Button("🏆 开始打擂");
        Button deactBtn   = new Button("⏸ 停用用户");

        startBtn.setOnAction(e -> controller.start());
        stopBtn.setOnAction(e -> controller.stop());
        newUserBtn.setOnAction(e -> showCreateUserDialog());
        contestBtn.setOnAction(e -> showStartContestDialog());
        deactBtn.setOnAction(e -> showDeactivateDialog());

        ComboBox<String> symbolBox = new ComboBox<>();
        for (StockInfo s : controller.getStockUniverse()) symbolBox.getItems().add(s.symbol());
        symbolBox.setValue(controller.getCurrentSymbol());
        symbolBox.setOnAction(e -> controller.setCurrentSymbol(symbolBox.getValue()));

        toolbar.getChildren().addAll(startBtn, stopBtn, newUserBtn, contestBtn, deactBtn,
                new Separator(), new Label("当前标的:"), symbolBox,
                new Separator(), new Label("就绪"));

        VBox left = new VBox(10, buildStockTree(), buildOrderPanel());
        left.setPrefWidth(400);

        CandleChart candleChart = new CandleChart(controller.getKline().candles);
        candleChart.setPrefHeight(280);
        candleChart.setStyle("-fx-border-color: #333;");

        VBox depth = buildDepthPane();
        VBox center = new VBox(10, buildPriceBar(), candleChart, depth);
        VBox.setVgrow(candleChart, Priority.SOMETIMES);
        VBox.setVgrow(depth,       Priority.ALWAYS);

        VBox right = buildLeaderboardPane();

        ListView<String> logView = new ListView<>(controller.tradeLog);
        logView.setPrefHeight(180);
        logView.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");

        HBox mainRow = new HBox(10, left, center, right);
        HBox.setHgrow(center, Priority.ALWAYS);
        VBox.setVgrow(mainRow, Priority.ALWAYS);

        VBox full = new VBox(10, toolbar, mainRow, logView);
        VBox.setVgrow(mainRow, Priority.ALWAYS);
        root.setCenter(full);

        return new Scene(root, 1500, 860);
    }
        private VBox buildLeaderboardPane() {
        VBox box = new VBox(5);
        // 1. 稍微加宽整个排行榜容器
        box.setPrefWidth(460); 
        box.setPadding(new Insets(8));
        box.setStyle("-fx-background-color: #fafafa; -fx-border-color: #ccc; -fx-border-radius: 4;");

        Label title = new Label("🏆 擂台排行榜");
        title.setFont(Font.font("System", FontWeight.BOLD, 15));

        TableView<MarketSnapshot.AccountRow> table = new TableView<>(controller.accountRows);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("暂无参赛者，请点击顶部【开始打擂】"));

        // 2. 重新设计每一列，并设置固定的宽度，防止被挤压成省略号
        TableColumn<MarketSnapshot.AccountRow, Integer> rankCol = new TableColumn<>("名次");
        rankCol.setCellValueFactory(d -> new javafx.beans.property.SimpleIntegerProperty(d.getValue().rank()).asObject());
        rankCol.setPrefWidth(50);

        TableColumn<MarketSnapshot.AccountRow, String> idCol = new TableColumn<>("交易员");
        idCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().id()));
        idCol.setPrefWidth(90);

        TableColumn<MarketSnapshot.AccountRow, String> kindCol = new TableColumn<>("类型");
        kindCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().kind()));
        kindCol.setPrefWidth(80);

        TableColumn<MarketSnapshot.AccountRow, Double> eqCol = new TableColumn<>("总资产");
        eqCol.setCellValueFactory(d -> new javafx.beans.property.SimpleDoubleProperty(d.getValue().equity()).asObject());
        eqCol.setPrefWidth(110);
        // 让总资产保留两位小数显示
        eqCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : String.format("%.2f", item));
            }
        });

        TableColumn<MarketSnapshot.AccountRow, Double> retCol = new TableColumn<>("收益率");
        retCol.setCellValueFactory(d -> new javafx.beans.property.SimpleDoubleProperty(d.getValue().returnPct()).asObject());
        retCol.setPrefWidth(90);
        // 让收益率带百分号，并保留两位小数
        retCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(Double item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : String.format("%.2f%%", item));
            }
        });

        table.getColumns().add(rankCol);
        table.getColumns().add(idCol);
        table.getColumns().add(kindCol);
        table.getColumns().add(eqCol);
        table.getColumns().add(retCol);

        // 3. 颜色高亮保留
        table.setRowFactory(tv -> new TableRow<>() {
            @Override protected void updateItem(MarketSnapshot.AccountRow item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setStyle(""); return; }
                if (!item.active()) {
                    setStyle("-fx-background-color: #eeeeee; -fx-text-fill: #999999;"); // 停用灰色
                } else if (item.rank() == 1) {
                    setStyle("-fx-background-color: #ffd700; -fx-text-fill: black; -fx-font-weight: bold;"); // 金
                } else if (item.rank() == 2) {
                    setStyle("-fx-background-color: #c0c0c0; -fx-text-fill: black; -fx-font-weight: bold;"); // 银
                } else if (item.rank() == 3) {
                    setStyle("-fx-background-color: #cd7f32; -fx-text-fill: white; -fx-font-weight: bold;"); // 铜
                } else {
                    setStyle("");
                }
            }
        });

       VBox.setVgrow(table, Priority.ALWAYS);
        box.getChildren().addAll(title, table);
        return box;
    }
    private TreeView<StockInfo> buildStockTree() {
        TreeItem<StockInfo> root = new TreeItem<>(null);
        root.setExpanded(true);

        Map<String, Map<String, List<StockInfo>>> grouped = new LinkedHashMap<>();
        for (StockInfo s : controller.getStockUniverse()) {
            grouped.computeIfAbsent(s.market(), k -> new LinkedHashMap<>())
                   .computeIfAbsent(s.sector(), k -> new ArrayList<>())
                   .add(s);
        }

        for (var marketEntry : grouped.entrySet()) {
            TreeItem<StockInfo> marketNode = new TreeItem<>(new StockInfo("", marketEntry.getKey(), marketEntry.getKey(), "", 0));
            marketNode.setExpanded(true);
            for (var sectorEntry : marketEntry.getValue().entrySet()) {
                TreeItem<StockInfo> sectorNode = new TreeItem<>(new StockInfo("", sectorEntry.getKey(), "", sectorEntry.getKey(), 0));
                sectorNode.setExpanded(true);
                for (StockInfo s : sectorEntry.getValue()) sectorNode.getChildren().add(new TreeItem<>(s));
                marketNode.getChildren().add(sectorNode);
            }
            root.getChildren().add(marketNode);
        }

        TreeView<StockInfo> tree = new TreeView<>(root);
        tree.setShowRoot(false);
        tree.setPrefHeight(320);

        tree.setCellFactory(tv -> new TreeCell<>() {
            @Override protected void updateItem(StockInfo item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); }
                else if (item.symbol().isEmpty()) {
                    setText(item.market().isEmpty() ? item.sector() : item.market());
                    setStyle("-fx-font-weight: bold;");
                } else {
                    setText(String.format("%s %s  %.2f", item.name(), item.symbol(), item.initialPrice()));
                    setStyle("");
                }
            }
        });

              // 点叶子切标的
        tree.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) -> {
            if (sel != null && sel.getValue() != null && !sel.getValue().symbol().isEmpty()) {
                String symbol = sel.getValue().symbol();
                controller.setCurrentSymbol(symbol);
                
                // ★ 让顶部的下拉框同步更新
                // (需要你在 MainView 里把 symbolBox 声明为类的成员变量，这一步为了简单，先不弄，直接打印)
                
                // 弹出一个明显的提示
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("切换标的");
                alert.setHeaderText(null);
                alert.setContentText("已切换当前交易标的为: " + symbol + "\n请查看中间区域的 K 线和盘口是否更新。");
                // 自动关闭提示框
                new Thread(() -> {
                    try { Thread.sleep(1500); } catch (Exception e) {}
                    javafx.application.Platform.runLater(alert::close);
                }).start();
                alert.show();
            }
        });
      
        return tree;
    }

    private VBox buildOrderPanel() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(10));
        box.setStyle("-fx-background-color: #f4f4f4; -fx-border-color: #ccc; -fx-border-radius: 4;");

        Label title = new Label("手动下单");
        title.setFont(Font.font("System", FontWeight.BOLD, 14));

        ComboBox<String> traderBox = new ComboBox<>();
        traderBox.getItems().addAll(controller.getHumanTraderIds());
        traderBox.setValue("HUMAN-1");
        traderBox.setMaxWidth(Double.MAX_VALUE);
        controller.setUserListListener(id -> {
            if (!traderBox.getItems().contains(id)) traderBox.getItems().add(id);
        });

        TextField priceField = new TextField("175.00");
        TextField qtyField   = new TextField("10");

        Button buyBtn  = new Button("买入 BUY");
        Button sellBtn = new Button("卖出 SELL");
        buyBtn.setMaxWidth(Double.MAX_VALUE);
        sellBtn.setMaxWidth(Double.MAX_VALUE);
        buyBtn.setStyle("-fx-background-color: #d32f2f; -fx-text-fill: white;");
        sellBtn.setStyle("-fx-background-color: #388e3c; -fx-text-fill: white;");

        buyBtn.setOnAction(e -> submitOrder(traderBox, priceField, qtyField, Side.BUY));
        sellBtn.setOnAction(e -> submitOrder(traderBox, priceField, qtyField, Side.SELL));

        box.getChildren().addAll(title, new Label("身份:"), traderBox, new Label("价格:"), priceField, new Label("数量:"), qtyField, new Separator(), buyBtn, sellBtn);
        return box;
    }

    private void submitOrder(ComboBox<String> traderBox, TextField priceField, TextField qtyField, Side side) {
        try {
            String traderId = traderBox.getValue();
            if (traderId == null) { controller.tradeLog.add(0, "请先选择身份"); return; }
            double price = Double.parseDouble(priceField.getText());
            int qty = Integer.parseInt(qtyField.getText());
            controller.placeManualOrder(controller.getCurrentSymbol(), side, price, qty, traderId);
        } catch (Exception ex) {
            controller.tradeLog.add(0, "输入非法: " + ex.getMessage());
        }
    }

    private HBox buildPriceBar() {
        HBox bar = new HBox(20);
        bar.setPadding(new Insets(8));
        bar.setStyle("-fx-background-color: #222; -fx-border-radius: 4;");
        bar.setAlignment(Pos.CENTER_LEFT);

        for (StockInfo s : controller.getStockUniverse()) {
            Label lbl = new Label(s.symbol() + "  --");
            lbl.setFont(Font.font("Monospaced", FontWeight.BOLD, 13));
            lbl.setStyle("-fx-text-fill: #00e676;");
            controller.priceLabels.put(s.symbol(), lbl);
            bar.getChildren().add(lbl);
        }

        javafx.animation.Timeline timer = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), e -> {
                    Map<String, Double> prices = controller.getEngine().getLastPrices();
                    for (Map.Entry<String, Label> en : controller.priceLabels.entrySet()) {
                        Double p = prices.get(en.getKey());
                        if (p != null) en.getValue().setText(en.getKey() + "  " + String.format("%.2f", p));
                    }
                }));
        timer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        timer.play();

        ScrollPane scroll = new ScrollPane(bar);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setStyle("-fx-background: #222;");
        HBox wrapper = new HBox(scroll);
        HBox.setHgrow(scroll, Priority.ALWAYS);
        return wrapper;
    }

    private VBox buildDepthPane() {
        VBox box = new VBox(5);
        box.setPadding(new Insets(8));
        box.setStyle("-fx-background-color: #fafafa; -fx-border-color: #ccc; -fx-border-radius: 4;");

        Label title = new Label("订单簿深度");
        title.setFont(Font.font("System", FontWeight.BOLD, 13));

        TableView<MarketSnapshot.Level> askTable = new TableView<>(controller.askRows);
        askTable.setPrefHeight(140);
        askTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<MarketSnapshot.Level, Double> askPrice = new TableColumn<>("卖价 ASK");
        askPrice.setCellValueFactory(d -> new javafx.beans.property.SimpleDoubleProperty(d.getValue().price()).asObject());
        TableColumn<MarketSnapshot.Level, Integer> askQty = new TableColumn<>("数量");
        askQty.setCellValueFactory(d -> new javafx.beans.property.SimpleIntegerProperty(d.getValue().qty()).asObject());
        askTable.getColumns().addAll(askPrice, askQty);

        TableView<MarketSnapshot.Level> bidTable = new TableView<>(controller.bidRows);
        bidTable.setPrefHeight(140);
        bidTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<MarketSnapshot.Level, Double> bidPrice = new TableColumn<>("买价 BID");
        bidPrice.setCellValueFactory(d -> new javafx.beans.property.SimpleDoubleProperty(d.getValue().price()).asObject());
        TableColumn<MarketSnapshot.Level, Integer> bidQty = new TableColumn<>("数量");
        bidQty.setCellValueFactory(d -> new javafx.beans.property.SimpleIntegerProperty(d.getValue().qty()).asObject());
        bidTable.getColumns().addAll(bidPrice, bidQty);

        box.getChildren().addAll(title, new Label("ASKS:"), askTable, new Label("BIDS:"), bidTable);
        return box;
    }

    private void showCreateUserDialog() {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle("新建用户");
        dlg.setHeaderText("创建一个新的交易账户");
        TextField nameField = new TextField(); nameField.setPromptText("如 HUMAN-2");
        TextField cashField = new TextField("100000");
        GridPane grid = new GridPane(); grid.setHgap(10); grid.setVgap(10); grid.setPadding(new Insets(20));
        grid.add(new Label("账户名:"), 0, 0); grid.add(nameField, 1, 0);
        grid.add(new Label("初始资金:"), 0, 1); grid.add(cashField, 1, 1);
        dlg.getDialogPane().setContent(grid);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dlg.setResultConverter(bt -> {
            if (bt != ButtonType.OK) return null;
            try {
                String name = nameField.getText().trim();
                double cash = Double.parseDouble(cashField.getText().trim());
                String err = controller.createContestant(name, cash, MainController.CONTEST_INITIAL_SHARES_PER_SYMBOL);
                if (err != null) { new Alert(Alert.AlertType.ERROR, err, ButtonType.OK).showAndWait(); return null; }
            } catch (NumberFormatException ex) { new Alert(Alert.AlertType.ERROR, "资金格式错误", ButtonType.OK).showAndWait(); }
            return bt;
        });
        dlg.showAndWait();
    }

    private void showStartContestDialog() {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle("开始打擂");
        dlg.setHeaderText("批量创建参赛者");
        TextField countField = new TextField("5");
        TextField prefixField = new TextField("PLAYER");
        GridPane grid = new GridPane(); grid.setHgap(10); grid.setVgap(10); grid.setPadding(new Insets(20));
        grid.add(new Label("参赛人数:"), 0, 0); grid.add(countField, 1, 0);
        grid.add(new Label("名字前缀:"), 0, 1); grid.add(prefixField, 1, 1);
        dlg.getDialogPane().setContent(grid);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dlg.setResultConverter(bt -> {
            if (bt != ButtonType.OK) return null;
            try {
                int count = Integer.parseInt(countField.getText().trim());
                if (count <= 0 || count > 100) { new Alert(Alert.AlertType.ERROR, "人数需在 1~100 之间", ButtonType.OK).showAndWait(); return null; }
                String prefix = prefixField.getText().trim();
                if (prefix.isEmpty()) prefix = "PLAYER";
                controller.startContest(count, prefix);
            } catch (NumberFormatException ex) { new Alert(Alert.AlertType.ERROR, "人数格式错误", ButtonType.OK).showAndWait(); }
            return bt;
        });
        dlg.showAndWait();
    }

    private void showDeactivateDialog() {
        List<String> ids = controller.getHumanTraderIds();
        if (ids.isEmpty()) { new Alert(Alert.AlertType.INFORMATION, "没有可停用的用户", ButtonType.OK).showAndWait(); return; }
        ChoiceDialog<String> dlg = new ChoiceDialog<>(ids.get(0), ids);
        dlg.setTitle("停用用户"); dlg.setHeaderText("停用后该账户将拒单");
        dlg.showAndWait().ifPresent(controller::deactivateUser);
    }
}