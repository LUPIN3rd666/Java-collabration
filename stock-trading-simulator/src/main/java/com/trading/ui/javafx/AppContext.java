package com.trading.ui.javafx;

import com.trading.config.AgentConfig;
import com.trading.config.AppConfig;
import com.trading.config.ConfigLoader;
import com.trading.model.TraderKind;
import com.trading.simulation.Agent;
import com.trading.simulation.SimulationMarket;
import com.trading.ui.chart.ChartClock;
import com.trading.ui.javafx.data.MarketUiSnapshot;
import com.trading.ui.javafx.model.RunSettings;
import com.trading.ui.javafx.model.TraderOption;
import com.trading.ui.javafx.model.TraderSwitchModel;
import com.trading.ui.javafx.service.FxTasks;
import com.trading.ui.javafx.service.RunConfigService;
import com.trading.ui.javafx.service.UiEventBus;
import com.trading.ui.javafx.service.UiLogService;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared application services for all FXML controllers.
 *
 * <p>Created once by {@link GuiApp}; controllers only receive it through
 * {@link #setContext(AppContext)} after FXML injection, which keeps FXML
 * constructors argument-free.</p>
 */
public final class AppContext {

    private final AppConfig baseConfig;
    private final RunConfigService configService;
    private final UiLogService logService;
    private final UiEventBus eventBus;
    private final ExecutorService uiExecutor;
    private final ExecutorService runExecutor;
    private final FxTasks tasks;
    private final ChartClock clock;
    private final List<TraderOption> traderOptions;
    private final Map<String, TraderOption> optionsById;
    private final TraderSwitchModel switchModel;
    private final StringProperty selectedTraderId;
    private final BooleanProperty logVisible = new SimpleBooleanProperty(true);
    private final SimpleObjectProperty<RunSettings> runSettings;
    private final RunSessionManager sessions;

    public AppContext() {
        this.baseConfig = ConfigLoader.loadDefault();
        this.configService = new RunConfigService(baseConfig);
        this.logService = new UiLogService();
        this.eventBus = new UiEventBus();
        this.uiExecutor = Executors.newFixedThreadPool(2, daemonFactory("ui-worker"));
        this.runExecutor = Executors.newSingleThreadExecutor(daemonFactory("sim-runner"));
        this.tasks = new FxTasks(uiExecutor);
        this.clock = ChartClock.defaultClock(configService.chartTickMinutes(),
                baseConfig.getTicksPerDay());

        this.traderOptions = baseConfig.getAgents().stream()
                .map(TraderOption::from).toList();
        Map<String, TraderOption> byId = new LinkedHashMap<>();
        for (TraderOption option : traderOptions) {
            byId.put(option.getAgentId(), option);
        }
        this.optionsById = Map.copyOf(byId);
        this.switchModel = new TraderSwitchModel(traderOptions);

        String firstId = traderOptions.isEmpty() ? null : traderOptions.get(0).getAgentId();
        this.selectedTraderId = new SimpleStringProperty(firstId);
        selectedTraderId.addListener((observable, oldValue, newValue) -> {
            if (newValue != null && optionsById.containsKey(newValue)) {
                switchModel.select(newValue);
            }
        });

        this.runSettings = new SimpleObjectProperty<>(
                RunSettings.defaults(baseConfig).withSteps(10_000));
        this.sessions = new RunSessionManager(baseConfig, configService, logService,
                eventBus, runExecutor, clock);
        this.sessions.setCurrentSettings(runSettings.get());
        this.sessions.initialize();
        this.logService.setTraceId(sessions.getTraceId());
        logService.info("GUI 启动，基础配置已加载；股票=" + baseConfig.getStocks().keySet());
    }

    public AppConfig getBaseConfig() {
        return baseConfig;
    }

    public RunConfigService getConfigService() {
        return configService;
    }

    public UiLogService getLogService() {
        return logService;
    }

    public UiEventBus getEventBus() {
        return eventBus;
    }

    public FxTasks getTasks() {
        return tasks;
    }

    public ChartClock getClock() {
        return clock;
    }

    public RunSessionManager getSessions() {
        return sessions;
    }

    public List<TraderOption> getTraderOptions() {
        // The trader pool can change between runs (iteration 7 config dialog).
        // Read the current market when one exists; fall back to the start-up
        // snapshot before the first session is built.
        SimulationMarket market = sessions.getMarket();
        if (market == null) {
            return traderOptions;
        }
        return market.getAgents().values().stream()
                .map(agent -> TraderOption.from(agent.getConfig()))
                .toList();
    }

    public TraderSwitchModel getTraderSwitch() {
        return switchModel;
    }

    public StringProperty selectedTraderIdProperty() {
        return selectedTraderId;
    }

    public String getSelectedTraderId() {
        return selectedTraderId.get();
    }

    public void selectTrader(String agentId) {
        if (agentId == null) {
            return;
        }
        boolean exists = getTraderOptions().stream()
                .anyMatch(option -> option.getAgentId().equals(agentId));
        if (exists) {
            selectedTraderId.set(agentId);
        }
    }

    public TraderOption getSelectedOption() {
        String id = selectedTraderId.get();
        if (id == null) {
            return null;
        }
        return getTraderOptions().stream()
                .filter(option -> option.getAgentId().equals(id))
                .findFirst().orElse(null);
    }

    public TraderKind getSelectedKind() {
        TraderOption option = getSelectedOption();
        return option == null ? null : option.getKind();
    }

    public AgentConfig getSelectedAgentConfig() {
        String id = selectedTraderId.get();
        return id == null ? null : findAgentConfig(id);
    }

    public AgentConfig findAgentConfig(String agentId) {
        SimulationMarket market = sessions.getMarket();
        if (market != null) {
            Agent agent = market.getAgents().get(agentId);
            if (agent != null) {
                return agent.getConfig();
            }
        }
        return baseConfig.getAgents().stream()
                .filter(agent -> agent.getId().equals(agentId))
                .findFirst().orElse(null);
    }

    public SimpleObjectProperty<RunSettings> runSettingsProperty() {
        return runSettings;
    }

    public RunSettings getRunSettings() {
        return runSettings.get();
    }

    public void setRunSettings(RunSettings settings) {
        runSettings.set(settings);
        sessions.setCurrentSettings(settings);
    }

    public BooleanProperty logVisibleProperty() {
        return logVisible;
    }

    public boolean isLogVisible() {
        return logVisible.get();
    }

    public void setLogVisible(boolean visible) {
        logVisible.set(visible);
    }

    public MarketUiSnapshot currentSnapshot() {
        return sessions.snapshot();
    }

    public List<String> getSymbols() {
        return List.copyOf(baseConfig.getStocks().keySet());
    }

    public void shutdown() {
        sessions.shutdown();
        eventBus.clear();
        uiExecutor.shutdownNow();
        runExecutor.shutdownNow();
    }

    private static ThreadFactory daemonFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
