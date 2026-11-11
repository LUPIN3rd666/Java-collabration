package com.example.trading.ui;

import com.example.trading.agent.AITrader;
import com.example.trading.agent.Agent;
import com.example.trading.engine.MarketListener;
import com.example.trading.engine.MatchingEngine;
import com.example.trading.model.*;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Label;
import javafx.util.Duration;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class MainController implements MarketListener {

    private final MatchingEngine engine;
    private final KLineAggregator kline;
    private final List<Agent> agents = new ArrayList<>();
    private final List<Thread> agentThreads = new ArrayList<>();

    private final List<StockInfo> stockUniverse = List.of(
            new StockInfo("sh600519", "贵州茅台", "沪市主板", "白酒",   1680.00),
            new StockInfo("sh601318", "中国平安", "沪市主板", "保险",     45.00),
            new StockInfo("sh688981", "中芯国际", "科创板",   "半导体",   52.00),
            new StockInfo("sh688111", "金山办公", "科创板",   "软件",    280.00),
            new StockInfo("sz000858", "五粮液",   "深市主板", "白酒",    145.00),
            new StockInfo("sz000001", "平安银行", "深市主板", "银行",     11.50),
            new StockInfo("sz300750", "宁德时代", "创业板",   "新能源",  180.00),
            new StockInfo("sz300059", "东方财富", "创业板",   "券商",     14.00),
            new StockInfo("bj430047", "诺思兰德", "北交所",   "生物医药",  8.50),
            new StockInfo("AAPL",     "苹果",     "美股",     "科技",    175.50),
            new StockInfo("GOOGL",    "谷歌",     "美股",     "科技",    141.80),
            new StockInfo("TSLA",     "特斯拉",   "美股",     "新能源",  245.30)
    );

    public final ObservableList<String> tradeLog = FXCollections.observableArrayList();
    public final ObservableList<MarketSnapshot.AccountRow> accountRows = FXCollections.observableArrayList();
    public final ObservableList<MarketSnapshot.Level> askRows = FXCollections.observableArrayList();
    public final ObservableList<MarketSnapshot.Level> bidRows = FXCollections.observableArrayList();
    public final Map<String, Label> priceLabels = new HashMap<>();

    private Timeline snapshotTimer;
    private String currentSymbol = "AAPL";
    private boolean running = false;
    private Consumer<String> userListListener;

    public static final double CONTEST_INITIAL_CASH = 100_000;
    public static final int    CONTEST_INITIAL_SHARES_PER_SYMBOL = 100;

    public MainController() {
        Map<String, Double> prices = new LinkedHashMap<>();
        for (StockInfo s : stockUniverse) prices.put(s.symbol(), s.initialPrice());

        kline = new KLineAggregator(2000, 60);
        kline.setDownstream(this);
        engine = new MatchingEngine(prices, kline);

        engine.registerAccount(new Account("HUMAN-1", CONTEST_INITIAL_CASH, "HUMAN"));
        Account ai1 = new Account("AI-1", 50_000, "AI");
        Account ai2 = new Account("AI-2", 50_000, "AI");
        engine.registerAccount(ai1);
        engine.registerAccount(ai2);
        ai1.addShares("AAPL", 100);
        ai1.addShares("GOOGL", 100);
        ai2.addShares("TSLA", 100);

        agents.add(new AITrader("AI-1", ai1, engine, 1500));
        agents.add(new AITrader("AI-2", ai2, engine, 2000));
    }

    public void start() {
        if (running) return;
        running = true;
        for (Agent a : agents) {
            Thread t = new Thread(a, a.getId());
            t.setDaemon(true);
            t.start();
            agentThreads.add(t);
        }
        snapshotTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> refreshSnapshot()));
        snapshotTimer.setCycleCount(Timeline.INDEFINITE);
        snapshotTimer.play();
        refreshSnapshot();
    }

    public void stop() {
        if (!running) return;
        running = false;
        agents.forEach(Agent::stop);
        agentThreads.forEach(Thread::interrupt);
        if (snapshotTimer != null) snapshotTimer.stop();
        appendLog("===== MARKET CLOSE =====");
        refreshSnapshot();
    }

    public void shutdown() {
        stop();
        engine.shutdown();
    }

    public String createContestant(String traderId, double cash, int sharesPerSymbol) {
        if (traderId == null || traderId.isBlank()) return "名字不能为空";
        if (traderId.startsWith("AI-"))              return "名字不能以 AI- 开头";
        if (cash <= 0)                                return "初始资金必须大于 0";
        if (sharesPerSymbol < 0)                      return "初始持仓不能为负";
        if (engine.getAccount(traderId) != null)      return "账户已存在: " + traderId;

        Account acc = new Account(traderId, cash, "CONTESTANT");
        for (String sym : engine.getSymbols()) acc.addShares(sym, sharesPerSymbol);
        engine.registerAccount(acc);

        Platform.runLater(() -> {
            if (userListListener != null) userListListener.accept(traderId);
            appendLog("[CONTESTANT JOIN] " + traderId + " cash=" + cash);
        });
        return null;
    }

    public void startContest(int count, String prefix) {
        for (int i = 1; i <= count; i++) {
            String id = prefix + "-" + i;
            String err = createContestant(id, CONTEST_INITIAL_CASH, CONTEST_INITIAL_SHARES_PER_SYMBOL);
            if (err != null) appendLog("[CONTEST] " + id + " 跳过: " + err);
        }
        appendLog("===== 打擂开始: " + count + " 名参赛者 =====");
    }

    public void deactivateUser(String id) {
        Account a = engine.getAccount(id);
        if (a == null) return;
        a.setActive(false);
        Platform.runLater(() -> {
            appendLog("[DEACTIVATE] " + id);
            refreshSnapshot();
        });
    }

    @Override
    public void onTrade(Trade trade) {
        String line = trade.toString();
        Platform.runLater(() -> {
            tradeLog.add(0, line);
            if (tradeLog.size() > 200) tradeLog.remove(tradeLog.size() - 1);
        });
    }

    @Override
    public void onReject(String traderId, String reason) {
        Platform.runLater(() -> appendLog("[REJECT] " + traderId + " " + reason));
    }

    @Override
    public void onOrderExpired(Order order) {
        Platform.runLater(() -> appendLog(String.format("[EXPIRED] %s %s %.2f x %d",
                order.traderId, order.symbol, order.price, order.getRemaining())));
    }

    public void placeManualOrder(String symbol, Side side, double price, int qty, String traderId) {
        new Thread(() -> {
            boolean ok = engine.submitOrder(new Order(traderId, symbol, side, price, qty, 60_000L));
            if (!ok) Platform.runLater(() -> appendLog("[MANUAL-REJECT] " + symbol + " " + side));
        }, "manual-order").start();
    }

    public void setCurrentSymbol(String sym) {
        this.currentSymbol = sym;
        kline.setCurrentSymbol(sym);
    }

    private void refreshSnapshot() {
        Map<String, Double> prices = engine.getLastPrices();
        OrderBook book = engine.getBook(currentSymbol);
        if (book != null) {
            List<MarketSnapshot.Level> asks = new ArrayList<>();
            for (Order o : book.topAsks(5)) asks.add(new MarketSnapshot.Level(o.price, o.getRemaining()));
            List<MarketSnapshot.Level> bids = new ArrayList<>();
            for (Order o : book.topBids(5)) bids.add(new MarketSnapshot.Level(o.price, o.getRemaining()));
            askRows.setAll(asks);
            bidRows.setAll(bids);
        }

        List<Account> sorted = engine.getAccounts().values().stream()
                .filter(Account::isActive)
                .sorted((x, y) -> Double.compare(y.equity(prices), x.equity(prices)))
                .collect(Collectors.toList());

        List<MarketSnapshot.AccountRow> rows = new ArrayList<>();
        int rank = 1;
        for (Account a : sorted) {
            rows.add(new MarketSnapshot.AccountRow(
                    rank++, a.traderId, a.kind, a.isActive(),
                    a.getCash(), a.equity(prices), a.returnRate(prices), a.snapshotHoldings()));
        }
        for (Account a : engine.getAccounts().values()) {
            if (!a.isActive()) {
                rows.add(new MarketSnapshot.AccountRow(
                        -1, a.traderId, a.kind, false, a.getCash(), a.equity(prices), a.returnRate(prices), a.snapshotHoldings()));
            }
        }
        accountRows.setAll(rows);
    }

    private void appendLog(String msg) {
        tradeLog.add(0, msg);
        if (tradeLog.size() > 200) tradeLog.remove(tradeLog.size() - 1);
    }

    public MatchingEngine getEngine() { return engine; }
    public List<Agent> getAgents() { return agents; }
    public KLineAggregator getKline() { return kline; }
    public String getCurrentSymbol() { return currentSymbol; }
    public List<StockInfo> getStockUniverse() { return stockUniverse; }
    
    public List<String> getHumanTraderIds() {
        List<String> ids = new ArrayList<>();
        for (Account a : engine.getAccounts().values())
            if (!a.kind.equals("AI")) ids.add(a.traderId);
        Collections.sort(ids);
        return ids;
    }
    public void setUserListListener(Consumer<String> l) { this.userListListener = l; }
}
