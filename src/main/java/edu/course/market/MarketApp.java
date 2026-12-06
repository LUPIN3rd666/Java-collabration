package edu.course.market;

import javafx.animation.*;
import javafx.application.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.*;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.Duration;
import java.math.*;
import java.nio.file.*;
import java.util.*;
import static edu.course.market.Market.*;

/** 中文桌面界面。控件只消费快照；Timeline 与事件回调均运行在 JavaFX 应用线程。 */
public final class MarketApp extends Application {
    private Simulation simulation;
    private SimulationConfig config;
    private Timeline refreshTimer;
    private Stage stage;
    private final ComboBox<String> stock=new ComboBox<>(), human=new ComboBox<>();
    private final ComboBox<OrderType> orderType=new ComboBox<>(FXCollections.observableArrayList(OrderType.values()));
    private final Label aiStatus=new Label(),connection=new Label(),comparison=new Label();
    private final PasswordField secret=new PasswordField();
    private final TextField model=new TextField();
    private final TableView<List<String>> metrics=table("账户","类型","最大回撤","胜率","Sharpe（5秒）","已平仓笔数");
    private final ComboBox<Side> side=new ComboBox<>(FXCollections.observableArrayList(Side.values()));
    private final TextField price=new TextField(), quantity=new TextField("20");
    private final Label state=new Label(), time=new Label(), last=new Label(), summary=new Label(), message=new Label(), results=new Label();
    private final Button start=new Button("开始模拟"), pause=new Button("暂停"), finish=new Button("结束并导出"), reset=new Button("重新开始"), submit=new Button("提交委托"), cancel=new Button("撤销所选委托"), export=new Button("重新导出 CSV"), open=new Button("打开结果目录");
    private final TableView<List<String>> bids=table("档位","价格 / 元","数量 / 股"), asks=table("档位","价格 / 元","数量 / 股");
    private final TableView<List<String>> pending=table("订单号","股票","方向","限价","原始数量","剩余数量","状态");
    private final TableView<List<String>> history=table("订单号","股票","方向","类型","限价","原始数量","已成交","剩余","状态 / 原因");
    private final TableView<List<String>> trades=table("成交号","股票","成交价","数量","金额","买方","卖方","买单 / 卖单");
    private final TableView<List<String>> holdings=table("股票","总持仓","可用股票","冻结股票","最新价","持仓市值");
    private final TableView<List<String>> ranking=table("排名","账户","类型","总资产","盈亏","收益率");
    private final TableView<List<String>> allAccounts=table("账户","类型","可用现金","冻结现金","股票市值","总资产","盈亏");
    private final NumberAxis xAxis=new NumberAxis(), yAxis=new NumberAxis();
    private final LineChart<Number,Number> chart=new LineChart<>(xAxis,yAxis);
    private final TabPane tabs=new TabPane();
    private long chartCount=-1;
    private String chartSymbol="";
    private State previousState;

    @Override public void start(Stage stage) {
        this.stage=stage;
        try {
            String path=getParameters().getRaw().isEmpty()?"config/demo.properties":getParameters().getRaw().getFirst();
            config=SimulationConfig.load(Path.of(path)); simulation=new Simulation(config);
            build(); refresh();
            // 定时器仅负责轻量刷新；本地策略和 CSV IO 都由后台线程执行。
            refreshTimer=new Timeline(new KeyFrame(Duration.millis(500),e->refresh())); refreshTimer.setCycleCount(Animation.INDEFINITE); refreshTimer.play();
            stage.show();
        } catch(Exception e) {
            System.err.println("启动失败："+e.getMessage());
            Alert alert=new Alert(Alert.AlertType.ERROR,"启动失败："+e.getMessage(),ButtonType.OK); alert.setHeaderText("请检查配置与运行环境"); alert.showAndWait(); Platform.exit();
        }
    }
    private void build() {
        stock.getItems().setAll(config.stocks().keySet()); stock.getSelectionModel().selectFirst(); stock.setPrefWidth(150);
        for(AccountView a:simulation.snapshot().accounts()) if(a.kind()==Kind.HUMAN) human.getItems().add(a.id());
        human.getSelectionModel().selectFirst(); human.setPrefWidth(130); side.getSelectionModel().select(Side.BUY); side.setMaxWidth(Double.MAX_VALUE);
        price.setText(config.stocks().get(stock.getValue()).toPlainString());
        price.setPromptText("最多两位小数"); price.setAccessibleText("限价输入"); quantity.setAccessibleText("交易数量输入"); human.setAccessibleText("人工账户选择"); stock.setAccessibleText("股票选择");
        stock.setOnAction(e->{ price.setText(simulation.snapshot().prices().get(stock.getValue()).toPlainString()); refresh(); });
        human.setOnAction(e->refresh());
        Label title=new Label("连续竞价交易实验室"); title.getStyleClass().add("title");
        Label subtitle=new Label("多智能体股票模拟"); subtitle.getStyleClass().add("subtitle");
        VBox brand=new VBox(4,title,subtitle);
        Region spacer=new Region(); HBox.setHgrow(spacer,Priority.ALWAYS);
        state.getStyleClass().add("status"); time.getStyleClass().add("clock");
        HBox header=new HBox(24,brand,spacer,state,time); header.setAlignment(Pos.CENTER_LEFT); header.getStyleClass().add("header");
        FlowPane toolbar=new FlowPane(10,8,start,pause,finish,reset,aiStatus); toolbar.getStyleClass().add("toolbar");
        start.getStyleClass().add("primary"); submit.getStyleClass().add("primary");
        start.setOnAction(e->action(()->simulation.start()));
        pause.setOnAction(e->action(()-> { if(simulation.snapshot().state()==State.PAUSED) simulation.resume(); else simulation.pause(); }));
        finish.setOnAction(e->action(()->simulation.end()));
        reset.setOnAction(e->action(()-> { simulation.reset(); chartCount=-1; tabs.getSelectionModel().select(0); }));
        HBox accountBar=new HBox(12,new Label("人工账户"),human,summary); accountBar.setAlignment(Pos.CENTER_LEFT); accountBar.getStyleClass().add("account-bar");
        summary.setWrapText(true); HBox.setHgrow(summary,Priority.ALWAYS);

        orderType.setValue(OrderType.LIMIT);
        orderType.setOnAction(e->price.setDisable(orderType.getValue()==OrderType.MARKET));
        VBox entry=new VBox(6,heading("人工委托"),orderType,new Label("交易股票（行情与下单同步）"),stock,new Label("买卖方向"),side,new Label("限价 / 元"),price,new Label("数量 / 股"),quantity,submit);
        Label hint=new Label("买入冻结限价金额；卖出冻结股票。\n初始只持现金，请先买入再卖出。\n暂停期间可撤单。自成交将撤销旧单。"); hint.getStyleClass().add("muted"); hint.setWrapText(true); hint.setMinHeight(Region.USE_PREF_SIZE); entry.getChildren().add(hint);
        entry.setPrefWidth(235); entry.setMinWidth(210); entry.getStyleClass().add("card"); submit.setMaxWidth(Double.MAX_VALUE);
        submit.setOnAction(e->action(()-> {
            try { simulation.submit(new Request(human.getValue(),stock.getValue(),side.getValue(),orderType.getValue()==OrderType.MARKET?null:new BigDecimal(price.getText().trim()),Integer.parseInt(quantity.getText().trim()),orderType.getValue())); }
            catch(NumberFormatException ex) { throw new IllegalArgumentException("价格须为数字，数量须为整数；请检查输入。"); }
        }));
        xAxis.setLabel("成交序号（所选股票最近 160 笔）"); xAxis.setForceZeroInRange(false); yAxis.setLabel("成交价格 / 元"); yAxis.setForceZeroInRange(false);
        chart.setAnimated(false); chart.setLegendVisible(false); chart.setCreateSymbols(false); chart.setMinHeight(240); chart.setPrefHeight(340);
        last.getStyleClass().add("last-price");
        VBox chartCard=new VBox(6,heading("真实模拟成交走势"),last,chart); chartCard.getStyleClass().add("card"); chartCard.setMinWidth(340); VBox.setVgrow(chart,Priority.ALWAYS); HBox.setHgrow(chartCard,Priority.ALWAYS);
        asks.getStyleClass().add("asks"); bids.getStyleClass().add("bids"); asks.setPrefHeight(180); bids.setPrefHeight(180); asks.setMinHeight(175); bids.setMinHeight(175);
        VBox depth=new VBox(6,heading("卖盘前五档 · 低价优先"),asks,heading("买盘前五档 · 高价优先"),bids); depth.getStyleClass().add("card"); depth.setPrefWidth(285); depth.setMinWidth(250);
        HBox market=new HBox(12,entry,chartCard,depth); market.setPrefHeight(470); market.setMinHeight(470);

        cancel.setOnAction(e->action(()-> {
            List<String> row=pending.getSelectionModel().getSelectedItem();
            if(row==null) throw new IllegalArgumentException("请先在当前委托表中选择一笔订单");
            simulation.cancel(human.getValue(),Long.parseLong(row.getFirst()));
        }));
        VBox pendingBox=new VBox(8,cancel,pending); VBox.setVgrow(pending,Priority.ALWAYS);
        export.setOnAction(e->action(()->simulation.export()));
        open.setOnAction(e->action(()-> { if(simulation.exportPath()!=null) getHostServices().showDocument(simulation.exportPath().toUri().toString()); }));
        results.setWrapText(true); results.setMaxWidth(Double.MAX_VALUE);
        VBox rankBox=new VBox(8,new FlowPane(10,8,export,open),results,ranking); VBox.setVgrow(ranking,Priority.ALWAYS);
        addTab("当前委托",pendingBox); addTab("历史订单",history); addTab("全市场成交",trades); addTab("我的持仓",holdings); addTab("账户总览",allAccounts); addTab("收益排名 / 导出",rankBox);
        comparison.setWrapText(true);
        addTab("表现对比",new VBox(8,comparison,metrics));
        addTab("DeepSeek 设置",aiSettings());
        tabs.setPrefHeight(290); tabs.setMinHeight(240);
        Label assumption=new Label("演示假设（待老师确认）：系统账户提供有限资金与初始股票，不参加玩家排名。金额为模拟人民币，无真实交易。"); assumption.setWrapText(true); assumption.setMinHeight(Region.USE_PREF_SIZE); assumption.getStyleClass().add("muted");
        VBox content=new VBox(12,accountBar,market,tabs,assumption); content.setPadding(new Insets(14)); content.setMinWidth(1010); VBox.setVgrow(tabs,Priority.ALWAYS);
        ScrollPane scroll=new ScrollPane(content); scroll.setFitToWidth(true); scroll.setFitToHeight(true); scroll.setPannable(false);
        message.setWrapText(true); message.setMinHeight(42); message.setPadding(new Insets(8,16,8,16)); message.setMaxWidth(Double.MAX_VALUE); message.getStyleClass().add("footer");
        BorderPane root=new BorderPane(scroll,new VBox(header,toolbar),null,message,null);
        Rectangle2D bounds=Screen.getPrimary().getVisualBounds();
        Scene scene=new Scene(root,Math.min(1380,bounds.getWidth()-60),Math.min(950,bounds.getHeight()-70));
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/style.css")).toExternalForm());
        stage.setTitle("连续竞价交易实验室 · Java 课程项目"); stage.setScene(scene); stage.setMinWidth(1060); stage.setMinHeight(700);
        stage.setOnCloseRequest(e->{
            if(simulation.snapshot().state()!=State.ENDED) {
                e.consume(); simulation.end(); refresh();
                Alert notice=new Alert(Alert.AlertType.INFORMATION,"已结束并开始保存本场结果。保存完成后再次关闭窗口即可退出。",ButtonType.OK); notice.initOwner(stage); notice.setHeaderText("正在保存模拟结果"); notice.show();
            } else if(simulation.exporting() || simulation.exportPath()==null) {
                e.consume(); error("结果尚未保存成功。请等待或修复输出目录后点击重新导出 CSV。");
            }
        });
    }
    private Node aiSettings() {
        secret.setPromptText("填入密钥，或留空使用已配置密钥 / DEEPSEEK_API_KEY"); secret.setMaxWidth(430);
        model.setText(config.model()); model.setMaxWidth(280);
        Button test=new Button("测试连接"),enable=new Button("启用 DeepSeek"),disable=new Button("切回本地策略");
        Runnable apply=()->{ simulation.configureAi(secret.getText(),model.getText().strip()); secret.clear(); };
        test.setOnAction(e->action(()->{apply.run();simulation.testAi();}));
        enable.setOnAction(e->action(()->{apply.run();simulation.enableAi(true);}));
        disable.setOnAction(e->action(()->simulation.enableAi(false)));
        Label strategy=new Label("D1 策略："+DeepSeekStrategy.NAME+"\n"+DeepSeekStrategy.SUMMARY);
        strategy.setWrapText(true); strategy.setMinHeight(Region.USE_PREF_SIZE);
        connection.setWrapText(true); connection.setMinHeight(Region.USE_PREF_SIZE);
        VBox panel=new VBox(6,new Label("API 密钥（仅保留在本次运行）"),secret,new Label("模型名称"),model,
                new FlowPane(10,6,test,enable,disable),strategy,connection,
                new Label("测试连接会发送一次简短请求。启用后，D1 只在模拟运行时请求交易决策。"));
        panel.setPadding(new Insets(8)); ScrollPane scroll=new ScrollPane(panel); scroll.setFitToWidth(true); return scroll;
    }
    private void action(Runnable operation) { try { operation.run(); refresh(); } catch(Exception e) { error(e.getMessage()); } }
    private void error(String text) { Alert a=new Alert(Alert.AlertType.ERROR,text,ButtonType.OK); a.initOwner(stage); a.setHeaderText("操作未完成"); a.showAndWait(); }
    private static Label heading(String text) { Label l=new Label(text); l.getStyleClass().add("section-title"); return l; }
    private void addTab(String text,Node content) { Tab t=new Tab(text,content); t.setClosable(false); tabs.getTabs().add(t); }
    private static TableView<List<String>> table(String... names) {
        TableView<List<String>> t=new TableView<>(); t.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN); t.setPlaceholder(new Label("暂无记录"));
        for(int i=0;i<names.length;i++) {
            final int index=i; TableColumn<List<String>,String> c=new TableColumn<>(names[i]);
            c.setCellValueFactory(d->new ReadOnlyStringWrapper(d.getValue().get(index))); c.setMinWidth(65); c.setPrefWidth(110); t.getColumns().add(c);
        }
        return t;
    }
    private static List<String> row(Object... values) { return Arrays.stream(values).map(String::valueOf).toList(); }
    private static String money(BigDecimal v) { return String.format(Locale.ROOT,"%,.2f",v); }
    private static String percent(BigDecimal v) { return v.multiply(BigDecimal.valueOf(100)).setScale(2,RoundingMode.HALF_UP)+"%"; }
    private static String status(Status s) { return switch(s) { case OPEN->"待成交";case PARTIAL->"部分成交";case FILLED->"全部成交";case CANCELLED->"已撤销"; }; }
    private static String kind(Kind k) { return switch(k) { case HUMAN->"人工";case LOCAL->"本地策略";case DEEPSEEK->"DeepSeek";case RESERVE->"未参赛（预留）";case LIQUIDITY->"系统流动性"; }; }
    private static void fill(TableView<List<String>> table,List<List<String>> rows) {
        List<String> selected=table.getSelectionModel().getSelectedItem();
        table.getItems().setAll(rows);
        if(selected!=null) for(List<String> r:rows) if(r.getFirst().equals(selected.getFirst())) { table.getSelectionModel().select(r); break; }
    }
    private void refresh() {
        if(simulation==null || human.getValue()==null || stock.getValue()==null) return;
        Snapshot s=simulation.snapshot(); String symbol=stock.getValue(), id=human.getValue(); AccountView a=s.account(id);
        state.setText(switch(s.state()) { case READY->"● 准备就绪";case RUNNING->"● 运行中";case PAUSED->"● 已暂停";case ENDED->"● 已结束"; });
        int remaining=simulation.remainingSeconds(); time.setText(String.format("%02d:%02d",remaining/60,remaining%60));
        summary.setText("可用现金  ¥"+money(a.availableCash())+"     冻结  ¥"+money(a.frozenCash())+"     总资产  ¥"+money(a.equity())+"     盈亏  "+money(a.pnl())+"（"+percent(a.returnRate())+"）");
        summary.setStyle("-fx-text-fill:"+(a.pnl().signum()<0?"#087f65":"#b44545")+";");
        var ai=simulation.aiView();
        aiStatus.setText((ai.enabled()?"DeepSeek + 本地策略":"本地策略")+"  ·  本场已调用 "+ai.used()+" 次"+(ai.left()<0?"（不限次数）":" / 剩余 "+ai.left()+" 次"));
        connection.setText(ai.connection()+"　|　"+ai.recent()+(ai.left()==0?"　|　本程序调用次数已达上限（不是 DeepSeek 余额不足）":""));
        message.setText(simulation.message());
        start.setDisable(s.state()!=State.READY); pause.setDisable(s.state()!=State.RUNNING && s.state()!=State.PAUSED); pause.setText(s.state()==State.PAUSED?"继续":"暂停");
        finish.setDisable(s.state()==State.ENDED || s.state()==State.READY); reset.setDisable(s.state()!=State.ENDED || simulation.exporting() || simulation.exportPath()==null);
        submit.setDisable(s.state()!=State.RUNNING); cancel.setDisable(s.state()!=State.RUNNING && s.state()!=State.PAUSED); export.setDisable(s.state()!=State.ENDED || simulation.exporting()); open.setDisable(simulation.exportPath()==null);
        Depth d=s.depths().get(symbol); fillDepth(bids,d.bids(),"买"); fillDepth(asks,d.asks(),"卖");
        List<OrderView> mine=s.orders().stream().filter(o->o.account().equals(id)).sorted(Comparator.comparingLong(OrderView::id).reversed()).toList();
        fill(pending,mine.stream().filter(o->o.status()==Status.OPEN || o.status()==Status.PARTIAL).map(o->row(o.id(),o.symbol(),o.side(),money(o.price()),o.quantity(),o.remaining(),status(o.status()))).toList());
        fill(history,mine.stream().map(o->row(o.id(),o.symbol(),o.side(),o.type(),o.price()==null?"—":money(o.price()),o.quantity(),o.quantity()-o.remaining(),o.remaining(),status(o.status())+" "+o.reason())).toList());
        fill(trades,s.trades().reversed().stream().map(t->row(t.id(),t.symbol(),money(t.price()),t.quantity(),money(t.amount()),t.buyer(),t.seller(),t.buyOrder()+" / "+t.sellOrder())).toList());
        fill(holdings,a.positions().entrySet().stream().map(p->row(p.getKey(),p.getValue().total(),p.getValue().available(),p.getValue().frozen(),money(s.prices().get(p.getKey())),money(s.prices().get(p.getKey()).multiply(BigDecimal.valueOf(p.getValue().total()))))).toList());
        List<List<String>> ranks=new ArrayList<>(); int n=0;
        for(AccountView v:s.ranking()) ranks.add(row(++n,v.id()+" "+v.name(),kind(v.kind()),money(v.equity()),money(v.pnl()),percent(v.returnRate())));
        fill(ranking,ranks);
        comparison.setText((s.state()==State.ENDED?"最终":"实时")+"平均收益率   "+String.join("     ",Performance.groups(s).stream().map(g->kind(g.kind())+"（"+g.count()+"户）"+(g.meanReturn()==null?"数据不足":percent(g.meanReturn()))).toList())+"　|　个人指标在结束后计算");
        var scores=simulation.finalScores();
        fill(metrics,s.ranking().stream().filter(v->scores.containsKey(v.id())).map(v->{var m=scores.get(v.id());
            return row(v.id(),kind(v.kind()),m.drawdown()==null?"数据不足":percent(m.drawdown()),m.winRate()==null?"数据不足":percent(m.winRate()),
                    m.sharpe()==null?"数据不足":String.format(Locale.ROOT,"%.3f",m.sharpe()),m.closedTrades());}).toList());
        fill(allAccounts,s.accounts().stream().map(v->row(v.id(),kind(v.kind()),money(v.availableCash()),money(v.frozenCash()),money(v.equity().subtract(v.cash())),money(v.equity()),v.kind()==Kind.LIQUIDITY?"不参赛":money(v.pnl()))).toList());
        results.setText(s.state()!=State.ENDED?"实时排名；结束后显示最终结果并导出。":simulation.exporting()?"正在保存 CSV…":simulation.exportPath()==null?"导出未成功，请查看下方错误并重试。":"最终排名 · 已保存至 "+simulation.exportPath());
        if(s.state()==State.ENDED && previousState!=State.ENDED) tabs.getSelectionModel().select(5); previousState=s.state();
        List<Trade> selected=s.trades().stream().filter(t->t.symbol().equals(symbol)).toList();
        last.setText(symbol+"   ¥"+money(s.prices().get(symbol))+"   "+(selected.isEmpty()?"配置初始价 · 尚无成交":"最新成交价 · 累计 "+selected.size()+" 笔"));
        if(chartCount!=selected.size() || !chartSymbol.equals(symbol)) {
            XYChart.Series<Number,Number> series=new XYChart.Series<>();
            for(int i=Math.max(0,selected.size()-160);i<selected.size();i++) series.getData().add(new XYChart.Data<>(i+1,selected.get(i).price().doubleValue()));
            chart.getData().setAll(List.of(series)); chartCount=selected.size(); chartSymbol=symbol;
        }
    }
    private void fillDepth(TableView<List<String>> table,List<Level> levels,String prefix) {
        List<List<String>> rows=new ArrayList<>(); int n=0; for(Level l:levels) rows.add(row(prefix+(++n),money(l.price()),l.quantity())); fill(table,rows);
    }
    @Override public void stop() { if(refreshTimer!=null) refreshTimer.stop(); if(simulation!=null) simulation.close(); }
}
