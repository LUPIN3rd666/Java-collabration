package com.trading.ui.javafx;

import com.trading.config.AppConfig;
import com.trading.event.MarketEvent;
import com.trading.event.MarketEventListener;
import com.trading.llm.LlmServices;
import com.trading.llm.LlmTelemetry;
import com.trading.model.Account;
import com.trading.model.TraderKind;
import com.trading.simulation.AgentErrorEvent;
import com.trading.simulation.AgentErrorListener;
import com.trading.simulation.Decision;
import com.trading.simulation.MarketBootstrap;
import com.trading.simulation.SimulationCallback;
import com.trading.simulation.SimulationMarket;
import com.trading.simulation.SimulationReport;
import com.trading.simulation.SimulationRunner;
import com.trading.ui.chart.ChartClock;
import com.trading.ui.javafx.data.MarketDataCollector;
import com.trading.ui.javafx.service.LogCategory;
import com.trading.ui.javafx.service.StatusMessageEvent;
import com.trading.ui.javafx.service.SubscriptionBag;
import com.trading.ui.javafx.service.UiEventBus;
import com.trading.ui.javafx.service.UiLogService;

import java.util.List;
import java.util.Locale;

/**
 * One independent experiment: a brand-new market, its runner, its chart
 * collector and the listeners that belong to this run only.
 *
 * <p>Creating a new session for every Start/Reset is what makes runs
 * independent: accounts, books, holdings and prices all come back from the
 * configuration instead of leaking from the previous run.</p>
 */
public final class RunSession implements AutoCloseable {

    private final AppConfig config;
    private final SimulationMarket market;
    private final MarketDataCollector collector;
    private final SimulationRunner runner;
    private final String traceId;
    private final SubscriptionBag resources = new SubscriptionBag();
    private final SimulationCallback callback;
    private final UiEventBus eventBus;

    public RunSession(AppConfig config, ChartClock clock, String traceId,
                      UiLogService log) {
        this(config, clock, traceId, log, null);
    }

    public RunSession(AppConfig config, ChartClock clock, String traceId,
                      UiLogService log, UiEventBus eventBus) {
        this.config = config;
        this.traceId = traceId;
        this.eventBus = eventBus;
        this.market = MarketBootstrap.create(config);
        this.collector = new MarketDataCollector(market, clock);

        MarketEventListener marketEvents = event -> logEvent(log, event);
        market.addEventListener(marketEvents);
        resources.addCleanup(() -> market.removeEventListener(marketEvents));

        LlmServices llmServices = market.getLlmServices();
        if (llmServices != null) {
            LlmTelemetry.Listener llmListener = trace -> logLlm(log, trace);
            llmServices.getTelemetry().addListener(llmListener);
            resources.addCleanup(() -> llmServices.getTelemetry().removeListener(llmListener));
        }

        AgentErrorListener agentErrors = event -> logAgentError(log, event);
        this.runner = new SimulationRunner(market, agentErrors, null, null);

        this.callback = new SimulationCallback() {
            @Override
            public void onTick(int tick, int total, List<Decision> decisions,
                               List<com.trading.model.Trade> trades) {
                collector.onTick(tick, trades);
                logLlmDecisions(log, market, decisions);
                publishRejections(log, eventBus, decisions);
            }

            @Override
            public void onDayRollover(int tick, int day, int cancelledOrders) {
                log.info(LogCategory.MARKET, String.format(Locale.ROOT,
                        "交易日切换: tick=%d day=%d 撤销挂单=%d", tick, day, cancelledOrders));
            }

            @Override
            public void onFinished(SimulationReport report) {
                collector.forcePublish();
                log.info(LogCategory.SYSTEM, String.format(Locale.ROOT,
                        "Run 完成: %d/%d ticks, trades=%d, volume=%d, elapsed=%dms",
                        report.getStepsCompleted(), report.getStepsRequested(),
                        report.getTradeCount(), report.getVolume(),
                        report.getElapsedMillis()));
            }
        };
    }

    public AppConfig getConfig() {
        return config;
    }

    public SimulationMarket getMarket() {
        return market;
    }

    public MarketDataCollector getCollector() {
        return collector;
    }

    public SimulationRunner getRunner() {
        return runner;
    }

    public SimulationCallback getCallback() {
        return callback;
    }

    public String getTraceId() {
        return traceId;
    }

    /**
     * @return total equity of one agent, used by the UI header only
     */
    public double equityOf(String agentId) {
        Account account = market.getEngine().getAccount(agentId);
        return account == null ? 0.0
                : account.getEquity(market.getEngine().getLastPrices());
    }

    @Override
    public void close() {
        resources.close();
    }

    private static void logEvent(UiLogService log, MarketEvent event) {
        log.info(LogCategory.MARKET, String.format(Locale.ROOT,
                "市场事件 %s %s 请求 %+.2f%% 实际 %+.2f%%",
                event.getType(), event.getSymbol(),
                event.getRequestedPercent(), event.getAppliedPercent()));
    }

    private static void logAgentError(UiLogService log, AgentErrorEvent event) {
        log.error(LogCategory.ERROR, String.format(Locale.ROOT,
                "Agent 异常 %s @tick %d: %s: %s (连续=%d, 总计=%d%s)",
                event.getAgentId(), event.getTick(), event.getExceptionType(),
                event.getMessage(), event.getConsecutiveErrors(), event.getTotalErrors(),
                event.isHalted() ? ", 已熔断" : ""));
    }

    private static void logLlm(UiLogService log, LlmTelemetry.Trace trace) {
        String message = String.format(Locale.ROOT, "[LLM %s] tick=%d %s %s",
                trace.getAgentId(), trace.getTick(), trace.getType(),
                truncate(trace.getMessage(), 6_000));
        switch (trace.getType()) {
            case ERROR -> log.warn(LogCategory.ERROR, message);
            case HALT -> log.error(LogCategory.ERROR, message);
            default -> log.info(LogCategory.LLM, message);
        }
    }

    /**
     * LLM order/cancel results are logged here because only the runner knows
     * whether the engine accepted the intent. WAIT is already covered by the
     * parsed-decision trace, so it is not repeated every tick.
     */
    private static void logLlmDecisions(UiLogService log, SimulationMarket market,
                                        List<Decision> decisions) {        for (Decision decision : decisions) {
            if (decision.isSkipped()) {
                continue;
            }
            if (market.getTraderKind(decision.getAgentId()) != TraderKind.LLM) {
                continue;
            }
            boolean actionable = decision.getIntent().isOrder() || decision.getIntent().isCancel();
            if (!actionable) {
                continue;
            }
            String message = String.format(Locale.ROOT, "[LLM %s] %s -> %s (%s)",
                    decision.getAgentId(),
                    decision.getIntent().toString(),
                    decision.isAccepted() ? "ACCEPTED" : "REJECTED",
                    decision.getDetail());
            if (decision.isAccepted()) {
                log.info(LogCategory.TRADE, message);
            } else {
                log.warn(LogCategory.ERROR, message);
            }
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }

    private static final int MAX_REJECTION_LOGS_PER_TICK = 3;

    /**
     * Pushes every engine rejection (manual intent, strategy intent or LLM
     * decision) to the main status bar, but logs at most a few per tick to keep
     * the log readable during a large trader-pool run.
     */
    private static void publishRejections(UiLogService log, UiEventBus eventBus,
                                          List<Decision> decisions) {
        if (eventBus == null) {
            return;
        }
        int logged = 0;
        for (Decision decision : decisions) {
            if (decision.isSkipped() || decision.isAccepted()) {
                continue;
            }
            String message = "交易被拒绝 " + decision.getAgentId() + ": "
                    + truncate(decision.getDetail(), 180);
            if (logged++ < MAX_REJECTION_LOGS_PER_TICK) {
                log.warn(LogCategory.ERROR, message);
            }
            eventBus.publish(new StatusMessageEvent(message, true));
        }
    }
}
