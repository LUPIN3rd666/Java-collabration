package com.trading.simulation;

import com.trading.config.BlackSwanPlan;
import com.trading.engine.MatchingEngine;
import com.trading.engine.TradingException;
import com.trading.model.Account;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.PriceBand;
import com.trading.model.Rationale;
import com.trading.model.Side;
import com.trading.model.Trade;
import com.trading.strategy.Action;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.StrategyContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Drives the simulation clock.
 *
 * <p>A tick works as follows:</p>
 * <ol>
 *   <li>set the market clock and fire any scheduled black-swan event;</li>
 *   <li>for every agent in a freshly shuffled order, check its personal
 *       {@code decideIntervalTick}; skipped agents keep their resting orders
 *       untouched and do not call their strategy;</li>
 *   <li>on a decision tick, optionally cancel the agent's own resting orders,
 *       build the compact context and submit the resulting intent;</li>
 *   <li>close the trading day every {@code ticksPerDay} ticks.</li>
 * </ol>
 *
 * <p>All parameters are cached in {@link SimulationConfig} and {@link Agent}
 * at construction. The loop never reads a properties file.</p>
 */
public final class SimulationRunner {

    private final SimulationMarket market;
    private final MatchingEngine engine;
    private final SimulationConfig config;
    private final Random random;
    private final AgentErrorListener agentErrorListener;
    private final MarketSnapshotListener marketSnapshotListener;
    private final EquityCurveListener equityCurveListener;
    private boolean agentErrorReportingFailed;
    private boolean snapshotReportingFailed;
    private boolean equityCurveReportingFailed;

    /** Immutable snapshots taken once at start-up. */
    private final List<String> symbols;
    private final List<Agent> agents;

    /** Recent last prices per symbol, oldest first, capped at the context limit. */
    private final Map<String, Deque<Double>> priceHistory = new LinkedHashMap<>();

    public SimulationRunner(SimulationMarket market) {
        this(market, null, null, null);
    }

    public SimulationRunner(SimulationMarket market,
                            AgentErrorListener agentErrorListener,
                            MarketSnapshotListener marketSnapshotListener) {
        this(market, agentErrorListener, marketSnapshotListener, null);
    }

    /**
     * @param agentErrorListener      receives one event per failed agent/tick,
     *                                may be {@code null}
     * @param marketSnapshotListener receives periodic rows after matching and
     *                                valuation, may be {@code null}
     * @param equityCurveListener    receives one aggregate point per tick,
     *                                may be {@code null}
     */
    public SimulationRunner(SimulationMarket market,
                            AgentErrorListener agentErrorListener,
                            MarketSnapshotListener marketSnapshotListener,
                            EquityCurveListener equityCurveListener) {
        this.market = market;
        this.engine = market.getEngine();
        this.config = SimulationConfig.from(market.getConfig());
        this.random = new Random(config.getRandomSeed() * 31L + 7L);
        this.symbols = List.copyOf(market.getSymbols());
        this.agents = List.copyOf(market.getAgents().values());
        this.agentErrorListener = agentErrorListener;
        this.marketSnapshotListener = marketSnapshotListener;
        this.equityCurveListener = equityCurveListener;

        resetRunState();
    }

    /**
     * Runs {@code steps} ticks without cancellation.
     */
    public SimulationReport run(int steps, long delayMillis, SimulationCallback callback)
            throws InterruptedException {
        return run(steps, delayMillis, callback, () -> false);
    }

    /**
     * @param steps        number of ticks to execute
     * @param delayMillis  pause after each tick, 0 for as fast as possible
     * @param callback     progress observer, may be {@code null}
     * @param cancelled    polled before every tick; return {@code true} to stop
     * @return summary of the run
     * @throws InterruptedException when the waiting thread is interrupted
     */
    public SimulationReport run(int steps, long delayMillis, SimulationCallback callback,
                                BooleanSupplier cancelled) throws InterruptedException {
        return run(steps, delayMillis, callback, cancelled, () -> false);
    }

    /**
     * @param steps        number of ticks to execute
     * @param delayMillis  pause after each tick, 0 for as fast as possible
     * @param callback     progress observer, may be {@code null}
     * @param cancelled    polled before every tick; return {@code true} to stop
     * @param paused       while {@code true}, the tick clock waits without advancing
     * @return summary of the run
     * @throws InterruptedException when the waiting thread is interrupted
     */
    public SimulationReport run(int steps, long delayMillis, SimulationCallback callback,
                                BooleanSupplier cancelled, BooleanSupplier paused)
            throws InterruptedException {
        if (steps < 1) {
            throw new IllegalArgumentException("steps must be >= 1");
        }
        if (delayMillis < 0) {
            throw new IllegalArgumentException("delayMillis must be >= 0");
        }

        // A run is a fresh measurement window: never mix equity, trades,
        // realized PnL or HALTED counters with a previous run.
        resetRunState();

        long started = System.currentTimeMillis();
        int completed = 0;

        for (int tick = 1; tick <= steps; tick++) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                break;
            }
            waitWhilePaused(paused, cancelled);
            if (cancelled != null && cancelled.getAsBoolean()) {
                break;
            }

            int tradesBefore = engine.getTradeCount();
            List<Decision> decisions = tick(tick);
            List<Trade> newTrades = engine.getTradesSince(tradesBefore);

            if (callback != null) {
                callback.onTick(tick, steps, decisions, newTrades);
            }

            completed = tick;

            if (tick % config.getTicksPerDay() == 0) {
                int day = tick / config.getTicksPerDay();
                int cancelledOrders = engine.rolloverDay();
                if (callback != null) {
                    callback.onDayRollover(tick, day, cancelledOrders);
                }
            }

            if (delayMillis > 0) {
                Thread.sleep(delayMillis);
            }
        }

        SimulationReport report = new SimulationReport(
                completed, steps,
                engine.getTradeCount(),
                engine.getTotalVolume(),
                System.currentTimeMillis() - started,
                engine.getLastPrices());

        verifyAccountingInvariant();

        if (callback != null) {
            callback.onFinished(report);
        }
        return report;
    }

    /**
     * Fails loudly (stderr) when an agent with zero fills does not match the
     * buy-and-hold benchmark. A mismatch means some P&amp;L is not accounted for
     * by the opening basket or by executions.
     */
    private void verifyAccountingInvariant() {
        List<String> violations = Leaderboard.verifyZeroTradeBaseline(Leaderboard.rank(market));
        if (violations.isEmpty()) {
            return;
        }
        System.err.println("WARNING: zero-fill agents diverge from the benchmark:");
        for (String violation : violations) {
            System.err.println("  " + violation);
        }
    }

    private static void waitWhilePaused(BooleanSupplier paused, BooleanSupplier cancelled)
            throws InterruptedException {
        if (paused == null) {
            return;
        }
        while (paused.getAsBoolean()) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
    }

    /**
     * Clears every run-scoped history and reseeds the runner clock. Accounts,
     * resting orders and last prices are kept as the starting state of the new
     * run.
     */
    private void resetRunState() {
        engine.resetHistory();
        for (Agent agent : agents) {
            agent.resetRuntimeState();
        }
        random.setSeed(config.getRandomSeed() * 31L + 7L);
        market.setCurrentTick(0);

        priceHistory.clear();
        for (String symbol : symbols) {
            Deque<Double> history = new ArrayDeque<>();
            history.addLast(engine.getLastPrice(symbol));
            priceHistory.put(symbol, history);
        }
    }

    /**
     * Executes one tick and returns what every agent did or why it was idle.
     */
    public List<Decision> tick(int tickNumber) {
        market.setCurrentTick(tickNumber);
        engine.resetTickVolume();
        applyScheduledBlackSwan(tickNumber);

        List<Agent> order = new ArrayList<>(agents);
        Collections.shuffle(order, random);

        List<Decision> decisions = new ArrayList<>(order.size());
        for (Agent agent : order) {
            decisions.addAll(decideFor(agent, tickNumber));
        }

        recordPrices();
        afterMatchAndValuation(tickNumber);
        notifyTickComplete(tickNumber);
        return decisions;
    }

    /**
     * Gives every strategy the complete tick volume after all agents have
     * acted. The LLM bar aggregator uses this instead of the partial volume it
     * would see during its own decision.
     */
    private void notifyTickComplete(int tickNumber) {
        Map<String, Double> prices = engine.getLastPrices();
        Map<String, Long> volumes = engine.getTickVolumes();
        for (Agent agent : agents) {
            try {
                agent.getStrategy().onTickComplete(tickNumber, prices, volumes);
            } catch (RuntimeException ignored) {
                // Optional post-tick feedback; never break the clock.
            }
        }
    }

    private List<Decision> decideFor(Agent agent, int tick) {
        // A MANUAL desk is driven by the operator (GUI / console). Its hold
        // strategy is only a placeholder; the tick loop must not generate
        // automatic orders for it.
        if (agent.getTraderKind() == com.trading.model.TraderKind.MANUAL) {
            return List.of(Decision.skipped(agent.getId(),
                    "manual desk; waiting for user order"));
        }

        // A strategy can report its own fatal condition between ticks (the LLM
        // agent does this after its failure threshold). Propagate it to the
        // agent before the normal HALTED check.
        String strategyHalt = agent.getStrategy().getHaltReason();
        if (strategyHalt != null) {
            agent.halt(strategyHalt);
        }

        if (agent.isHalted()) {
            return List.of(Decision.skipped(agent.getId(),
                    "HALTED: " + agent.getHaltReason()));
        }
        if (!agent.isDecisionDue(tick)) {
            return List.of(Decision.skipped(agent.getId(),
                    "interval " + agent.getDecideIntervalTick()
                            + ", next at " + agent.getNextDecisionTick()));
        }

        // Mark before evaluating: a strategy that throws should not be retried
        // on every following tick.
        agent.markDecided(tick);

        try {
            return decideAndSubmit(agent, tick);
        } catch (Exception ex) {
            return handleDecisionFailure(agent, tick, ex);
        }
    }

    /**
     * Runs one decision and its submissions. Exceptions bubble up to the
     * per-agent isolation boundary in {@link #decideFor(Agent, int)}.
     */
    private List<Decision> decideAndSubmit(Agent agent, int tick) {
        int cancelledOrders = 0;
        boolean strategyCancel = false;
        if (!agent.isCancelBeforeDecide()) {
            try {
                strategyCancel = agent.getStrategy().shouldCancelOwnOrders(tick);
            } catch (RuntimeException ex) {
                // A broken optional hook must not break the tick; the normal
                // decideAll call below still reports strategy failures.
                strategyCancel = false;
            }
        }
        if (agent.isCancelBeforeDecide() || strategyCancel) {
            cancelledOrders = cancelActiveOrders(agent.getId());
        }

        StrategyContext context = buildContext(agent, tick);
        List<OrderIntent> intents = agent.getStrategy().decideAll(context);

        // The strategy returned normally: this is a successful decision even if
        // the engine later rejects an individual order.
        agent.recordDecisionSuccess();

        if (intents == null || intents.isEmpty()) {
            return List.of(new Decision(agent.getId(), OrderIntent.hold("no decision"), false,
                    "strategy returned no intents"));
        }

        String prefix = cancelledOrders > 0
                ? "cancelled " + cancelledOrders + " old order(s); " : "";

        List<Decision> decisions = new ArrayList<>(intents.size());
        for (OrderIntent intent : intents) {
            if (intent == null) {
                decisions.add(new Decision(agent.getId(), OrderIntent.hold("no decision"), false,
                        prefix + "strategy returned a null intent"));
                continue;
            }
            if (intent.isCancel()) {
                try {
                    engine.cancelOrder(intent.getOrderId(), agent.getId());
                    notifyIntentAccepted(agent, tick, intent);
                    decisions.add(new Decision(agent.getId(), intent, true,
                            prefix + "cancelled order #" + intent.getOrderId()));
                } catch (TradingException ex) {
                    decisions.add(new Decision(agent.getId(), intent, false,
                            prefix + "cancel #" + intent.getOrderId() + " rejected: "
                                    + ex.getReason() + ": " + ex.getMessage()));
                }
                continue;
            }
            if (!intent.isOrder()) {
                notifyIntentAccepted(agent, tick, intent);
                decisions.add(new Decision(agent.getId(), intent, true, prefix + "hold"));
                continue;
            }

            try {
                Order order = engine.submitLimitOrder(
                        agent.getId(), intent.getSymbol(), sideOf(intent.getAction()),
                        intent.getPrice(), intent.getQuantity(),
                        rationaleFor(agent, intent));
                notifyIntentAccepted(agent, tick, intent);
                String detail = prefix + "order #" + order.getId() + " " + order.getStatus()
                        + ", remaining " + order.getRemainingQuantity();
                decisions.add(new Decision(agent.getId(), intent, true, detail));
            } catch (TradingException ex) {
                decisions.add(new Decision(agent.getId(), intent, false,
                        prefix + ex.getReason() + ": " + ex.getMessage()));
            }
        }
        return List.copyOf(decisions);
    }

    /**
     * Central isolation point: one log line and at most one error event per
     * agent and tick. The agent is halted after its configured number of
     * consecutive failures; later ticks return HOLD without calling it again.
     */
    private List<Decision> handleDecisionFailure(Agent agent, int tick, Exception ex) {
        String exceptionType = ex.getClass().getSimpleName();
        String rawMessage = ex.getMessage() == null ? "" : ex.getMessage();
        String summary = truncate(rawMessage, 300);
        boolean haltedNow = agent.recordDecisionFailure(tick, exceptionType, summary);

        String oneLine = summary.replace('\n', ' ').replace('\r', ' ');
        String haltSuffix = haltedNow
                ? " HALTED: " + agent.getHaltReason().replace('\n', ' ').replace('\r', ' ')
                : "";
        System.err.printf(java.util.Locale.US,
                "[tick %d] agent %s %s: %s (consecutive=%d, total=%d)%s%n",
                tick, agent.getId(), exceptionType, oneLine,
                agent.getConsecutiveErrors(), agent.getTotalErrors(), haltSuffix);

        if (agentErrorListener != null) {
            try {
                agentErrorListener.onAgentError(new AgentErrorEvent(
                        tick, agent.getId(), exceptionType, summary,
                        agent.getConsecutiveErrors(), agent.getTotalErrors(),
                        agent.isHalted()));
            } catch (RuntimeException reportingFailure) {
                if (!agentErrorReportingFailed) {
                    agentErrorReportingFailed = true;
                    System.err.println("WARNING: agent error listener failed: "
                            + reportingFailure.getMessage());
                }
            }
        }

        String detail = "strategy failure: " + exceptionType + ": " + oneLine
                + (haltedNow ? " (HALTED)" : "");
        return List.of(new Decision(agent.getId(),
                OrderIntent.hold("strategy failure"), false, detail));
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    /**
     * Hook that runs after all agents have been matched and prices have been
     * recorded. It always records per-agent equity and, when a listener is
     * attached, emits one aggregate equity point per tick. Market snapshots are
     * additionally sampled every configured interval.
     */
    private void afterMatchAndValuation(int tick) {
        Map<String, Double> prices = engine.getLastPrices();
        List<Account> accounts = engine.getAccounts();

        double totalCash = 0.0;
        double totalEquity = 0.0;
        int totalPositionQty = 0;
        for (Account account : accounts) {
            double equity = account.getEquity(prices);
            totalCash += account.getTotalCash();
            totalEquity += equity;
            Agent agent = market.getAgent(account.getTraderId());
            agent.recordEquity(tick, equity);
            for (String symbol : symbols) {
                totalPositionQty += account.getTotalShares(symbol);
            }
        }

        java.time.LocalDateTime timestamp = java.time.LocalDateTime.now();
        if (equityCurveListener != null) {
            EquityCurveEvent curve = new EquityCurveEvent(tick, timestamp, totalCash,
                    totalEquity - totalCash, totalEquity, totalPositionQty);
            try {
                equityCurveListener.onEquityCurve(curve);
            } catch (RuntimeException reportingFailure) {
                if (!equityCurveReportingFailed) {
                    equityCurveReportingFailed = true;
                    System.err.println("WARNING: equity curve listener failed: "
                            + reportingFailure.getMessage());
                }
            }
        }

        if (marketSnapshotListener == null
                || !config.isMarketSnapshotEnabled()
                || config.getMarketSnapshotInterval() <= 0
                || tick % config.getMarketSnapshotInterval() != 0) {
            return;
        }

        for (String symbol : symbols) {
            int symbolPositionQty = 0;
            for (Account account : accounts) {
                symbolPositionQty += account.getTotalShares(symbol);
            }
            MarketSnapshotEvent snapshot = new MarketSnapshotEvent(tick, timestamp, symbol,
                    prices.get(symbol), totalCash, symbolPositionQty);
            try {
                marketSnapshotListener.onSnapshot(snapshot);
            } catch (RuntimeException reportingFailure) {
                if (!snapshotReportingFailed) {
                    snapshotReportingFailed = true;
                    System.err.println("WARNING: market snapshot listener failed: "
                            + reportingFailure.getMessage());
                }
            }
        }
    }

    /**
     * Wraps a strategy intent into the structured rationale persisted in
     * {@code orders.csv}. The human-readable intent text is kept as
     * {@code detail}; the engine appends the rejection reason when needed.
     */
    private static String rationaleFor(Agent agent, OrderIntent intent) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("strategy", agent.getStrategy().getName());
        attributes.put("action", intent.getAction().name());
        attributes.put("symbol", intent.getSymbol());
        attributes.put("price", String.format(java.util.Locale.US, "%.2f", intent.getPrice()));
        attributes.put("quantity", String.valueOf(intent.getQuantity()));
        attributes.put("detail", intent.getRationale());
        return Rationale.format(attributes);
    }

    private int cancelActiveOrders(String agentId) {
        int cancelled = 0;
        for (Order order : engine.getActiveOrders(agentId)) {
            try {
                engine.cancelOrder(order.getId(), agentId);
                cancelled++;
            } catch (TradingException ignored) {
                // It may have been filled between the snapshot and the call.
            }
        }
        return cancelled;
    }

    /**
     * Notifies a strategy that its intent actually reached the engine. A broken
     * optional callback must not fail the decision.
     */
    private static void notifyIntentAccepted(Agent agent, int tick, OrderIntent intent) {
        try {
            agent.getStrategy().onIntentAccepted(tick, intent);
        } catch (RuntimeException ignored) {
            // Optional feedback; never let it break the tick.
        }
    }

    private StrategyContext buildContext(Agent agent, int tick) {
        Map<String, Double> prices = engine.getLastPrices();
        Map<String, PriceBand> bands = engine.getPriceBands();

        Map<String, MarketDepth> depths = new LinkedHashMap<>();
        for (String symbol : symbols) {
            depths.put(symbol, engine.getMarketDepth(symbol, config.getDepthLevels()));
        }

        Map<String, List<Double>> history = new LinkedHashMap<>();
        for (Map.Entry<String, Deque<Double>> entry : priceHistory.entrySet()) {
            history.put(entry.getKey(), List.copyOf(entry.getValue()));
        }

        Account account = engine.getAccount(agent.getId());
        if (account == null) {
            throw new IllegalStateException("Unknown agent " + agent.getId());
        }

        List<Order> activeOrders = engine.getActiveOrders(agent.getId());
        List<Long> activeOrderIds = activeOrders.stream()
                .map(Order::getId)
                .toList();
        Set<String> activeOrderSymbols = activeOrders.stream()
                .map(Order::getSymbol)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<com.trading.strategy.ActiveOrderView> activeOrderViews =
                activeOrders.stream()
                        .map(order -> new com.trading.strategy.ActiveOrderView(
                                order.getId(), order.getSymbol(), order.getSide(),
                                order.getPrice(), order.getRemainingQuantity()))
                        .toList();

        // Historical executions are only needed by LLM agents. Building them
        // for every local strategy would add a needless history scan per tick.
        List<Trade> recentTrades = agent.getTraderKind() == com.trading.model.TraderKind.LLM
                ? engine.getRecentTradesFor(agent.getId(), 10)
                : List.of();

        // Minimal exposure of resting buy orders: the risk caps must count
        // orders that are accepted but not filled yet, otherwise the same
        // signal can stack multiple buys up to the cap every tick.
        double openBuyNotional = 0.0;
        Map<String, Double> openBuyNotionalBySymbol = new LinkedHashMap<>();
        for (Order order : activeOrders) {
            if (order.getSide() == Side.BUY) {
                double notional = order.getPrice() * order.getRemainingQuantity();
                openBuyNotional += notional;
                openBuyNotionalBySymbol.merge(order.getSymbol(), notional, Double::sum);
            }
        }

        return new StrategyContext(
                agent.getId(),
                account,
                prices,
                depths,
                bands,
                history,
                activeOrderIds,
                activeOrderSymbols,
                config.getFeeSchedule(),
                config.getPriceBoundPercent(),
                config.getSnapshotOptions(),
                tick,
                openBuyNotionalBySymbol,
                openBuyNotional,
                activeOrderViews,
                recentTrades,
                engine.getTickVolumes());
    }

    private void applyScheduledBlackSwan(int tick) {
        for (BlackSwanPlan plan : config.getBlackSwanPlans()) {
            if (plan.getTick() == tick) {
                market.triggerBlackSwan(plan.getSymbol(), plan.getChangePercent());
            }
        }
    }

    private void recordPrices() {
        for (String symbol : symbols) {
            Deque<Double> history = priceHistory.get(symbol);
            history.addLast(engine.getLastPrice(symbol));
            while (history.size() > config.getHistoryLimit()) {
                history.removeFirst();
            }
        }
    }

    private static Side sideOf(Action action) {
        return action == Action.BUY ? Side.BUY : Side.SELL;
    }
}
