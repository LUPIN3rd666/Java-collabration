package com.trading.ui.javafx.view;

import com.trading.ui.javafx.AppContext;
import com.trading.ui.javafx.model.RunSettings;
import com.trading.ui.javafx.service.Dialogs;
import com.trading.ui.javafx.service.RunState;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.stage.Window;

/**
 * Start / Stop / Reset controls, state badge and live TraceId.
 */
public final class MainControlController {

    @FXML
    private Button startButton;
    @FXML
    private Button pauseButton;
    @FXML
    private Button stopButton;
    @FXML
    private Button resetButton;
    @FXML
    private Label stateLabel;
    @FXML
    private Label traceLabel;
    @FXML
    private Label progressLabel;
    @FXML
    private ProgressBar progressBar;
    @FXML
    private TextField maxTicksField;
    @FXML
    private TextField ticksPerDayField;
    @FXML
    private Button logToggleButton;

    private AppContext context;

    public void setContext(AppContext context) {
        this.context = context;
        context.getSessions().stateProperty()
                .addListener((observable, oldValue, newValue) -> update());
        context.getSessions().traceIdProperty()
                .addListener((observable, oldValue, newValue) -> update());
        context.getSessions().progressProperty()
                .addListener((observable, oldValue, newValue) -> update());
        context.runSettingsProperty()
                .addListener((observable, oldValue, newValue) -> {
                    syncMaxTicks();
                    syncTicksPerDay();
                });
        context.logVisibleProperty()
                .addListener((observable, oldValue, newValue) -> update());
        syncMaxTicks();
        syncTicksPerDay();
        update();
    }

    public void update() {
        if (context == null) {
            return;
        }
        RunState state = context.getSessions().getState();
        stateLabel.setText(stateLabel(state));
        stateLabel.getStyleClass().removeAll("state-idle", "state-running",
                "state-paused", "state-stopping", "state-finished", "state-error");
        stateLabel.getStyleClass().add(switch (state) {
            case IDLE -> "state-idle";
            case RUNNING -> "state-running";
            case PAUSED -> "state-paused";
            case STOPPING -> "state-stopping";
            case FINISHED -> "state-finished";
            case ERROR -> "state-error";
        });
        traceLabel.setText(context.getSessions().getTraceId());

        boolean running = state == RunState.RUNNING || state == RunState.PAUSED
                || state == RunState.STOPPING;
        startButton.setDisable(running);
        pauseButton.setDisable(state != RunState.RUNNING && state != RunState.PAUSED);
        pauseButton.setText(state == RunState.PAUSED ? "继续" : "暂停");
        stopButton.setDisable(!running);
        resetButton.setDisable(state == RunState.STOPPING);
        maxTicksField.setDisable(running);
        ticksPerDayField.setDisable(running);

        int tick = context.getSessions().getTick();
        int steps = context.getSessions().getSteps();
        progressBar.setProgress(context.getSessions().getProgress());
        progressLabel.setText(tick + "/" + steps);
        logToggleButton.setText(context.isLogVisible() ? "隐藏日志" : "显示日志");
    }

    private void syncMaxTicks() {
        if (maxTicksField.isFocused()) {
            return;
        }
        maxTicksField.setText(String.valueOf(context.getRunSettings().getSteps()));
    }

    private void syncTicksPerDay() {
        if (ticksPerDayField.isFocused()) {
            return;
        }
        ticksPerDayField.setText(String.valueOf(context.getRunSettings().getTicksPerDay()));
    }

    @FXML
    private void onStart() {
        int maxTicks;
        int ticksPerDay;
        try {
            maxTicks = Integer.parseInt(maxTicksField.getText().trim());
            ticksPerDay = Integer.parseInt(ticksPerDayField.getText().trim());
        } catch (NumberFormatException e) {
            markInvalid("最大 Tick 和每交易日 tick 必须是正整数");
            return;
        }
        if (maxTicks < 1 || maxTicks > RunSettings.MAX_STEPS) {
            markInvalid("最大 Tick 必须在 1 - " + RunSettings.MAX_STEPS + " 之间");
            return;
        }
        if (ticksPerDay < 1 || ticksPerDay > RunSettings.MAX_TICKS_PER_DAY) {
            markInvalid("每交易日 tick 必须在 1 - " + RunSettings.MAX_TICKS_PER_DAY + " 之间");
            return;
        }
        maxTicksField.setStyle("");
        ticksPerDayField.setStyle("");
        RunSettings settings = context.getRunSettings()
                .withSteps(maxTicks)
                .withTicksPerDay(ticksPerDay);
        context.setRunSettings(settings);
        context.getSessions().start(settings);
    }

    private void markInvalid(String message) {
        maxTicksField.setStyle("-fx-border-color: #ef5350;");
        Window owner = startButton.getScene() == null ? null : startButton.getScene().getWindow();
        Dialogs.warn(owner, "最大 Tick", message);
    }

    @FXML
    private void onToggleLog() {
        context.setLogVisible(!context.isLogVisible());
        update();
    }

    @FXML
    private void onStop() {
        context.getSessions().stop();
    }

    @FXML
    private void onPause() {
        context.getSessions().togglePause();
    }

    @FXML
    private void onReset() {
        Window owner = startButton.getScene() == null ? null : startButton.getScene().getWindow();
        if (!Dialogs.confirm(owner, "重置会话",
                "将终止当前 Run 并重建初始 Market（账户、挂单、价格全部回到配置值）。继续？")) {
            return;
        }
        context.getSessions().reset();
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
