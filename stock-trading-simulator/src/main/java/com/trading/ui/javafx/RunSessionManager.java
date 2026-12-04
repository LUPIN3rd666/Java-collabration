package com.trading.ui.javafx;

import com.trading.config.AppConfig;
import com.trading.config.ConfigException;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationReport;
import com.trading.ui.chart.ChartClock;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.RunSettings;
import com.trading.ui.javafx.service.RunConfigService;
import com.trading.ui.javafx.service.RunState;
import com.trading.ui.javafx.service.RunStateEvent;
import com.trading.ui.javafx.service.UiEventBus;
import com.trading.ui.javafx.service.UiLogService;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the current {@link RunSession}. Start and Reset always create a fresh
 * market; Stop cancels the background task without touching the frozen
 * backend code.
 */
public final class RunSessionManager {

    private static final DateTimeFormatter TRACE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final AppConfig baseConfig;
    private final RunConfigService configService;
    private final UiLogService log;
    private final UiEventBus eventBus;
    private final ExecutorService runExecutor;
    private final ChartClock clock;

    private final ReadOnlyObjectWrapper<RunState> state =
            new ReadOnlyObjectWrapper<>(RunState.IDLE);
    private final ReadOnlyStringWrapper traceId = new ReadOnlyStringWrapper("-");
    private final ReadOnlyIntegerWrapper tick = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyIntegerWrapper steps = new ReadOnlyIntegerWrapper(0);
    private final ReadOnlyDoubleWrapper progress = new ReadOnlyDoubleWrapper(0.0);

    private RunSession session;
    private Task<SimulationReport> currentTask;
    private RunSettings currentSettings;
    private final AtomicBoolean paused = new AtomicBoolean(false);

    public RunSessionManager(AppConfig baseConfig,
                             RunConfigService configService,
                             UiLogService log,
                             UiEventBus eventBus,
                             ExecutorService runExecutor,
                             ChartClock clock) {
        this.baseConfig = baseConfig;
        this.configService = configService;
        this.log = log;
        this.eventBus = eventBus;
        this.runExecutor = runExecutor;
        this.clock = clock;
        this.currentSettings = RunSettings.defaults(baseConfig);
    }

    /**
     * Creates the idle preview market shown before the first run.
     */
    public void initialize() {
        try {
            AppConfig config = configService.build(currentSettings);
            session = new RunSession(config, clockFor(config), nextTraceId(), log, eventBus);
        } catch (IOException | ConfigException e) {
            log.error("初始化预览 Market 失败，使用基础配置", e);
            session = new RunSession(baseConfig, clockFor(baseConfig), nextTraceId(), log,
                    eventBus);
        }
        setTraceId(session.getTraceId());
        setState(RunState.IDLE, 0, currentSettings.getSteps());
    }

    /**
     * Starts a fresh independent experiment.
     */
    public void start(RunSettings settings) {
        RunState current = state.get();
        if (current == RunState.RUNNING || current == RunState.PAUSED
                || current == RunState.STOPPING) {
            log.warn("已有 Run 正在执行，请先终止");
            return;
        }
        paused.set(false);

        disposeSession();
        AppConfig config;
        try {
            config = configService.build(settings);
        } catch (IOException | ConfigException e) {
            log.setTraceId(traceId.get());
            log.error("无法生成 Run 配置", e);
            setState(RunState.ERROR, 0, settings.getSteps());
            return;
        }

        String trace = nextTraceId();
        log.setTraceId(trace);
        setTraceId(trace);
        currentSettings = settings;
        session = new RunSession(config, clockFor(config), trace, log, eventBus);
        log.info("启动 Run: " + settings.describe());
        setState(RunState.RUNNING, 0, settings.getSteps());

        final RunSession runSession = session;
        Task<SimulationReport> task = new Task<>() {
            @Override
            protected SimulationReport call() throws Exception {
                return runSession.getRunner().run(settings.getSteps(), settings.getDelayMillis(),
                        runSession.getCallback(), this::isCancelled, paused::get);
            }
        };

        task.setOnSucceeded(event -> {
            if (currentTask != task) {
                return;
            }
            paused.set(false);
            runSession.getCollector().forcePublish();
            setState(RunState.FINISHED, settings.getSteps(), settings.getSteps());
            log.info("Run 结束: " + task.getValue());
        });
        task.setOnCancelled(event -> {
            if (currentTask != task) {
                return;
            }
            paused.set(false);
            setState(RunState.IDLE, tick.get(), settings.getSteps());
            log.warn("Run 已被用户终止");
        });
        task.setOnFailed(event -> {
            if (currentTask != task) {
                return;
            }
            paused.set(false);
            Throwable error = task.getException();
            if (task.isCancelled()) {
                setState(RunState.IDLE, tick.get(), settings.getSteps());
                log.warn("Run 被中断");
            } else {
                setState(RunState.ERROR, tick.get(), settings.getSteps());
                log.error("Run 失败", error);
            }
        });

        currentTask = task;
        runExecutor.execute(task);
    }

    /**
     * Requests cancellation; the Task cancellation handler updates the state.
     */
    public void stop() {
        if (currentTask == null || currentTask.isDone()) {
            return;
        }
        paused.set(false);
        setState(RunState.STOPPING, tick.get(), currentSettings.getSteps());
        log.warn("请求终止当前 Run...");
        currentTask.cancel(true);
    }

    /**
     * Holds the tick clock without ending the run.
     */
    public void pause() {
        if (state.get() != RunState.RUNNING || currentTask == null || currentTask.isDone()) {
            return;
        }
        paused.set(true);
        setState(RunState.PAUSED, tick.get(), currentSettings.getSteps());
        log.info("Run 已暂停，tick 时钟保持当前进度");
    }

    /**
     * Continues the same run from the paused tick.
     */
    public void resume() {
        if (state.get() != RunState.PAUSED) {
            return;
        }
        paused.set(false);
        setState(RunState.RUNNING, tick.get(), currentSettings.getSteps());
        log.info("Run 已继续");
    }

    public void togglePause() {
        if (state.get() == RunState.PAUSED) {
            resume();
        } else {
            pause();
        }
    }

    public boolean isPaused() {
        return state.get() == RunState.PAUSED;
    }

    /**
     * Stops the run, releases listeners and builds a new preview market.
     */
    public void reset() {
        paused.set(false);
        if (currentTask != null && !currentTask.isDone()) {
            currentTask.cancel(true);
        }
        currentTask = null;
        disposeSession();

        AppConfig config;
        try {
            config = configService.build(currentSettings);
        } catch (IOException | ConfigException e) {
            log.error("重置时生成配置失败，使用基础配置", e);
            config = baseConfig;
        }
        String trace = nextTraceId();
        log.setTraceId(trace);
        setTraceId(trace);
        session = new RunSession(config, clockFor(config), trace, log, eventBus);
        log.info("会话已重置，新的 TraceId=" + trace);
        setState(RunState.IDLE, 0, currentSettings.getSteps());
    }

    public void shutdown() {
        if (currentTask != null) {
            currentTask.cancel(true);
        }
        currentTask = null;
        disposeSession();
    }

    public MarketUiSnapshot snapshot() {
        if (session == null) {
            return null;
        }
        MarketUiSnapshot snapshot = session.getCollector().snapshot();
        if (snapshot != null && (state.get() == RunState.RUNNING
                || state.get() == RunState.PAUSED)) {
            tick.set(snapshot.getTick());
            int total = steps.get();
            if (total > 0) {
                progress.set(Math.min(1.0, (double) snapshot.getTick() / total));
            }
        }
        return snapshot;
    }

    public SimulationMarket getMarket() {
        return session == null ? null : session.getMarket();
    }

    public RunSession getSession() {
        return session;
    }

    public RunSettings getCurrentSettings() {
        return currentSettings;
    }

    public void setCurrentSettings(RunSettings settings) {
        this.currentSettings = settings;
    }

    public ReadOnlyObjectProperty<RunState> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public RunState getState() {
        return state.get();
    }

    public ReadOnlyStringProperty traceIdProperty() {
        return traceId.getReadOnlyProperty();
    }

    public String getTraceId() {
        return traceId.get();
    }

    public ReadOnlyIntegerProperty tickProperty() {
        return tick.getReadOnlyProperty();
    }

    public int getTick() {
        return tick.get();
    }

    public ReadOnlyIntegerProperty stepsProperty() {
        return steps.getReadOnlyProperty();
    }

    public int getSteps() {
        return steps.get();
    }

    public ReadOnlyDoubleProperty progressProperty() {
        return progress.getReadOnlyProperty();
    }

    public double getProgress() {
        return progress.get();
    }

    private void disposeSession() {
        if (session != null) {
            session.close();
            session = null;
        }
    }

    private void setTraceId(String trace) {
        traceId.set(trace);
    }

    private void setState(RunState newState, int newTick, int newSteps) {
        state.set(newState);
        tick.set(Math.max(0, newTick));
        steps.set(Math.max(0, newSteps));
        double value = newSteps <= 0 ? 0.0
                : Math.min(1.0, (double) Math.max(0, newTick) / newSteps);
        progress.set(value);
        eventBus.publish(new RunStateEvent(newState, traceId.get(), newTick, newSteps));
    }

    private static String nextTraceId() {
        return "RUN-" + LocalDateTime.now().format(TRACE_TIME) + "-"
                + String.format(Locale.ROOT, "%04X",
                ThreadLocalRandom.current().nextInt(0x10000));
    }

    /**
     * A fresh clock for the new market, so a changed
     * {@code simulation.ticks.per.day} also moves the chart day boundary.
     */
    private ChartClock clockFor(AppConfig config) {
        return ChartClock.defaultClock(configService.chartTickMinutes(),
                config.getTicksPerDay());
    }
}
