package com.trading.ui.javafx.view;

import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.service.RunState;
import com.trading.ui.javafx.service.StatusMessageEvent;
import javafx.animation.AnimationTimer;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

/**
 * Main BorderPane controller. Wires the five views and owns the single
 * 200 ms UI refresh clock.
 */
public final class MainController {

    private static final long REFRESH_NANOS = 200_000_000L;

    @FXML
    private BorderPane root;
    @FXML
    private SplitPane mainSplit;
    @FXML
    private SplitPane rightSplit;
    @FXML
    private VBox strategyHost;
    @FXML
    private VBox logHost;
    @FXML
    private MainControlController mainControlController;
    @FXML
    private MarketController marketViewController;
    @FXML
    private TradingController tradingViewController;
    @FXML
    private LeaderboardController leaderboardViewController;
    @FXML
    private ControlController controlViewController;
    @FXML
    private StrategyConfigController strategyConfigController;
    @FXML
    private LogController logViewController;
    @FXML
    private Label statusLabel;
    @FXML
    private Label traceLabel;

    private AppContext context;
    private AnimationTimer refreshTimer;
    private long lastRefresh;
    private volatile String statusNote = "";
    private volatile boolean statusNoteError;
    private volatile long statusNoteNanos;

    public void setContext(AppContext context) {
        this.context = context;

        mainControlController.setContext(context);
        marketViewController.setContext(context);
        tradingViewController.setContext(context);
        leaderboardViewController.setContext(context);
        controlViewController.setContext(context);
        strategyConfigController.setContext(context);
        logViewController.setContext(context);
        logViewController.bindLogHost(rightSplit, logHost, mainSplit);
        syncRightRail();

        context.getEventBus().subscribe(StatusMessageEvent.class, event -> {
            statusNote = event.getMessage();
            statusNoteError = event.isError();
            statusNoteNanos = System.nanoTime();
        });

        updateStatus();
    }

    /**
     * Starts the one and only high-frequency UI clock. No controller redraws
     * from a backend callback directly.
     */
    public void startRefreshLoop() {
        if (refreshTimer != null) {
            return;
        }
        refreshTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (now - lastRefresh < REFRESH_NANOS) {
                    return;
                }
                lastRefresh = now;
                refreshAll();
            }
        };
        refreshTimer.start();
    }

    public void stopRefreshLoop() {
        if (refreshTimer != null) {
            refreshTimer.stop();
            refreshTimer = null;
        }
    }

    private void refreshAll() {
        if (context == null) {
            return;
        }
        logViewController.drain(context.getLogService());
        logViewController.refreshTrades(context);

        MarketUiSnapshot snapshot = context.currentSnapshot();
        if (snapshot != null) {
            marketViewController.update(snapshot);
            tradingViewController.update(snapshot);
            leaderboardViewController.update(snapshot);
            controlViewController.update(snapshot);
            strategyConfigController.update(snapshot);
        }
        mainControlController.update();
        updateStatus();
        syncRightRail();
    }

    /**
     * Keeps the strategy/log split in sync with the selected trader type,
     * without overriding a manual divider drag unless visibility changes.
     */
    private void syncRightRail() {
        boolean strategyVisible = strategyConfigController.isVisible();
        strategyHost.setVisible(strategyVisible);
        strategyHost.setManaged(strategyVisible);
        logViewController.setStrategyVisible(strategyVisible);
    }

    private void updateStatus() {
        RunState state = context.getSessions().getState();
        int tick = context.getSessions().getTick();
        int steps = context.getSessions().getSteps();
        String base = "状态: " + stateLabel(state)
                + "   tick " + tick + "/" + steps;
        if (!statusNote.isEmpty()
                && System.nanoTime() - statusNoteNanos < 8_000_000_000L) {
            base += "   最近: " + statusNote;
            statusLabel.setStyle(statusNoteError
                    ? "-fx-text-fill: #ef5350;" : "-fx-text-fill: #d7dde7;");
        } else {
            statusLabel.setStyle("");
        }
        statusLabel.setText(base);
        traceLabel.setText("TraceId: " + context.getSessions().getTraceId());
    }

    private static String stateLabel(RunState state) {
        return switch (state) {
            case IDLE -> "空闲";
            case RUNNING -> "运行中";
            case PAUSED -> "已暂停";
            case STOPPING -> "终止中";
            case FINISHED -> "已完成";
            case ERROR -> "错误";
        };
    }
}
