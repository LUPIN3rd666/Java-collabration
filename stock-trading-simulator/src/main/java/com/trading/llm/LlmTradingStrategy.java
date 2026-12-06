package com.trading.llm;

import com.trading.model.MarketDepth;
import com.trading.model.PriceBand;
import com.trading.model.Side;
import com.trading.model.TradingRules;
import com.trading.strategy.ActiveOrderView;
import com.trading.strategy.OrderIntent;
import com.trading.strategy.RiskBlockAware;
import com.trading.strategy.StrategyContext;
import com.trading.strategy.TradingStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;

/**
 * Asynchronous LLM trading agent.
 *
 * <h2>Why the tick loop never blocks</h2>
 * <p>{@link #decideAll(StrategyContext)} never waits for the network. When a
 * request is due it schedules {@link LlmClient#complete(LlmRequest)} and returns
 * WAIT immediately. The HTTP result is parsed on the client thread and stored as
 * a pending decision; the next decision tick applies it. One agent can have at
 * most one request in flight, so a slow model cannot flood the endpoint or
 * advance the market clock.</p>
 *
 * <h2>Failure policy</h2>
 * <p>Transport errors, malformed JSON, unknown CANCEL ids and orders that would
 * be rejected by the engine all increment a consecutive-failure counter. Once
 * the configured threshold is reached the strategy reports a halt reason; the
 * runner then moves the owning {@code Agent} to HALTED. A missing API key is
 * <em>not</em> a failure: the agent stays alive in WAIT state and logs one
 * warning.</p>
 *
 * <h2>Ownership</h2>
 * <p>BUY/SELL go through the normal engine path. CANCEL is emitted as an
 * {@link OrderIntent#cancel(long, String)} and dispatched by the runner with the
 * agent id, so the engine's ownership check remains authoritative.</p>
 */
public final class LlmTradingStrategy implements TradingStrategy, RiskBlockAware {

    /** Skip an aggressive LLM fill when the spread is wider than this. */
    private static final double MAX_EXECUTION_SPREAD_PERCENT = 1.5;

    /** Cancel/reprice a resting LLM order after this many ticks. */
    private static final int WORKING_REQUOTE_TICKS = 3;

    /** Maximum automatic requotes for one model decision. */
    private static final int MAX_REQUOTES = 3;

    private final LlmSettings settings;
    private final LlmClient client;
    private final LlmTelemetry telemetry;
    private final LlmBarAggregator bars = new LlmBarAggregator();
    private final LongSupplier nanoClock;

    private LlmDecision pending;
    private WorkingOrder working;
    private boolean inFlight;
    private long generation;
    private int consecutiveFailures;
    private int consecutiveRiskBlocks;
    private String haltReason;
    private int lastRequestTick;
    private int closedBarTick;
    private int lastKlineRequestBarTick;
    private boolean disabledNoted;
    private long lastRequestNanos = -1L;
    private long heartbeatBaseNanos;
    private boolean eventPending;
    private String eventReason;

    public LlmTradingStrategy(LlmSettings settings, LlmClient client, LlmTelemetry telemetry) {
        this(settings, client, telemetry, System::nanoTime);
    }

    /**
     * @param nanoClock monotonic clock used for the wall-clock cooldown; tests
     *                  inject a fake clock instead of sleeping for a minute
     */
    public LlmTradingStrategy(LlmSettings settings, LlmClient client, LlmTelemetry telemetry,
                              LongSupplier nanoClock) {
        this.settings = settings;
        this.client = client;
        this.telemetry = telemetry;
        this.nanoClock = nanoClock == null ? System::nanoTime : nanoClock;
        this.heartbeatBaseNanos = this.nanoClock.getAsLong();
    }

    @Override
    public String getName() {
        return "llm";
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        List<OrderIntent> intents = decideAll(context);
        if (intents.isEmpty()) {
            return OrderIntent.hold("llm: no intent");
        }
        for (OrderIntent intent : intents) {
            if (intent.isOrder() || intent.isCancel()) {
                return intent;
            }
        }
        return intents.get(0);
    }

    @Override
    public synchronized List<OrderIntent> decideAll(StrategyContext context) {
        if (haltReason != null) {
            return List.of(OrderIntent.hold("llm: halted (" + haltReason + ')'));
        }

        LlmDecision decision = pending;
        if (decision != null) {
            pending = null;
            return applyPending(decision, context);
        }

        if (working != null) {
            List<OrderIntent> maintained = maintainWorkingOrder(context);
            if (maintained != null) {
                return maintained;
            }
        }

        if (!client.isConfigured()) {
            if (!disabledNoted) {
                disabledNoted = true;
                telemetry.publish(context.getTick(), settings.getAgentId(),
                        LlmTelemetry.Type.NOTE,
                        "LLM API key not configured; agent will only WAIT "
                                + "(not counted as a failure or halt)");
            }
            return List.of(OrderIntent.hold("llm: API key not configured"));
        }

        if (inFlight) {
            return List.of(OrderIntent.hold("llm: previous request still in flight"));
        }

        if (settings.getTrigger() == LlmConfig.Trigger.EVENT) {
            detectEvent(context);
        }

        if (!shouldRequest(context.getTick())) {
            return List.of(OrderIntent.hold("llm: waiting for next trigger"));
        }

        try {
            request(context);
        } catch (RuntimeException ex) {
            inFlight = false;
            fail(context.getTick(), "request scheduling: " + ex.getMessage());
            return List.of(OrderIntent.hold("llm: request failed to start"));
        }
        return List.of(OrderIntent.hold("llm: thinking"));
    }

    private boolean shouldRequest(int tick) {
        if (!cooldownElapsed()) {
            return false;
        }
        if (tick - lastRequestTick < settings.getMinIntervalTicks()) {
            return false;
        }
        if (settings.getTrigger() == LlmConfig.Trigger.EVENT) {
            return eventPending || heartbeatDue();
        }
        if (settings.getTrigger() == LlmConfig.Trigger.KLINE) {
            // Bars are closed in onTickComplete(); request on the following
            // decision tick using the complete tick volume of the closed bar.
            return closedBarTick > lastKlineRequestBarTick;
        }
        return true;
    }

    /**
     * @return whether the wall-clock cooldown has elapsed; the cost guard is a
     *         real-time limit, not a simulation-tick limit
     */
    private boolean cooldownElapsed() {
        int seconds = settings.getMinIntervalSeconds();
        if (seconds <= 0 || lastRequestNanos < 0) {
            return true;
        }
        long elapsed = nanoClock.getAsLong() - lastRequestNanos;
        return elapsed >= seconds * 1_000_000_000L;
    }

    /**
     * EVENT mode still gets a low-frequency heartbeat. Without it a quiet market
     * produces no 1.5%-style events at all, so an LLM agent would never review
     * the market and therefore never trade. The heartbeat is bounded by the same
     * 60-second cooldown, so the call rate stays one request per agent per
     * heartbeat interval.
     */
    private boolean heartbeatDue() {
        int seconds = settings.getEventHeartbeatSeconds();
        if (seconds <= 0) {
            return false;
        }
        long base = lastRequestNanos >= 0 ? lastRequestNanos : heartbeatBaseNanos;
        return nanoClock.getAsLong() - base >= seconds * 1_000_000_000L;
    }

    /**
     * Latches an event trigger for the next allowed request. The trigger stays
     * pending while the cooldown is active, so a spike is not lost just because
     * the agent asked recently.
     */
    private void detectEvent(StrategyContext context) {
        if (eventPending) {
            return;
        }
        String reason = priceEvent(context);
        if (reason == null) {
            reason = bookEvent(context);
        }
        if (reason != null) {
            eventPending = true;
            eventReason = reason;
            telemetry.publish(context.getTick(), settings.getAgentId(),
                    LlmTelemetry.Type.NOTE, "event trigger: " + reason);
        }
    }

    private String priceEvent(StrategyContext context) {
        double threshold = settings.getEventPriceChangePercent();
        for (Map.Entry<String, List<Double>> entry : context.getPriceHistory().entrySet()) {
            List<Double> history = entry.getValue();
            if (history == null || history.size() < 2) {
                continue;
            }
            double previous = history.get(history.size() - 2);
            double last = history.get(history.size() - 1);
            if (!(previous > 0)) {
                continue;
            }
            double change = (last - previous) / previous * 100.0;
            if (Math.abs(change) >= threshold) {
                return String.format(Locale.US, "1m %s %+.2f%% (>= %.2f%%)",
                        entry.getKey(), change, threshold);
            }
        }
        return null;
    }

    private String bookEvent(StrategyContext context) {
        double ratioLimit = settings.getEventBookImbalanceRatio();
        int minDepth = settings.getEventBookMinDepth();
        for (Map.Entry<String, MarketDepth> entry : context.getDepths().entrySet()) {
            MarketDepth depth = entry.getValue();
            if (depth == null || !depth.hasBestBid() || !depth.hasBestAsk()) {
                continue;
            }
            long bidQty = totalQuantity(depth.getBids());
            long askQty = totalQuantity(depth.getAsks());
            if (bidQty <= 0 || askQty <= 0) {
                continue;
            }
            long larger = Math.max(bidQty, askQty);
            long smaller = Math.min(bidQty, askQty);
            double ratio = (double) larger / smaller;
            double mid = (depth.getBestBid() + depth.getBestAsk()) / 2.0;
            double spreadPercent = mid > 0
                    ? (depth.getBestAsk() - depth.getBestBid()) / mid * 100.0
                    : 0.0;
            if ((ratio >= ratioLimit && larger >= minDepth)
                    || spreadPercent >= settings.getEventSpreadPercent()) {
                return String.format(Locale.US,
                        "book %s imbalance %.1fx (%d/%d) spread %.2f%%",
                        entry.getKey(), ratio, bidQty, askQty, spreadPercent);
            }
        }
        return null;
    }

    private static long totalQuantity(List<com.trading.model.DepthLevel> levels) {
        long total = 0L;
        if (levels == null) {
            return total;
        }
        for (com.trading.model.DepthLevel level : levels) {
            if (level != null && level.getQuantity() > 0) {
                total += level.getQuantity();
            }
        }
        return total;
    }

    private void request(StrategyContext context) {
        LlmPrompt prompt = LlmPromptBuilder.build(context, settings, bars);
        int tick = context.getTick();
        if (settings.getTrigger() == LlmConfig.Trigger.KLINE) {
            lastKlineRequestBarTick = closedBarTick;
        }
        String triggerNote = settings.getTrigger() == LlmConfig.Trigger.EVENT
                ? "event=" + eventReason
                : "trigger=" + settings.getTrigger();
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.REQUEST,
                triggerNote + ", prompt chars=" + prompt.length()
                        + (settings.isLogPayload()
                        ? "\n[SYSTEM]\n" + prompt.getSystemPrompt()
                        + "\n[USER]\n" + prompt.getUserPrompt()
                        : " (payload logging off)"));

        long requestGeneration = generation;
        inFlight = true;
        lastRequestTick = tick;
        lastRequestNanos = nanoClock.getAsLong();
        eventPending = false;
        eventReason = null;
        LlmRequest request = new LlmRequest(settings.getModel(), prompt.getSystemPrompt(),
                prompt.getUserPrompt(), settings.getTemperature(), settings.getMaxTokens());
        client.complete(request).whenComplete(
                (raw, error) -> onComplete(requestGeneration, tick, raw, error));
    }

    private synchronized void onComplete(long requestGeneration, int tick,
                                         String raw, Throwable error) {
        if (requestGeneration != generation) {
            // The run was reset while this request was in flight; discard it.
            return;
        }
        inFlight = false;

        if (error != null) {
            fail(tick, "API failure: " + rootMessage(error));
            return;
        }

        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.RAW_RESPONSE,
                settings.isLogPayload()
                        ? safe(raw, 4_000)
                        : "response chars=" + (raw == null ? 0 : raw.length())
                        + " (payload logging off)");

        try {
            LlmDecision decision = LlmDecisionParser.parse(raw);
            pending = decision;
            telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.PARSED,
                    decision.toString());
        } catch (RuntimeException ex) {
            fail(tick, "protocol: " + ex.getMessage());
        }
    }

    /**
     * Cancels the agent's own stale orders before applying a fresh decision.
     * LLM decisions are at most one per minute; an order that did not fill in
     * that window is stale and would otherwise block the next marketable order.
     */
    private List<OrderIntent> applyPending(LlmDecision decision, StrategyContext context) {
        List<OrderIntent> intents = new ArrayList<>();
        working = null;
        if (decision.getKind() != LlmDecision.Kind.CANCEL) {
            for (ActiveOrderView order : context.getActiveOrders()) {
                intents.add(OrderIntent.cancel(order.getOrderId(),
                        "llm: refresh quote before new decision"));
            }
        }
        intents.add(toIntent(decision, context));
        return intents;
    }

    private OrderIntent toIntent(LlmDecision decision, StrategyContext context) {
        int tick = context.getTick();
        switch (decision.getKind()) {
            case WAIT -> {
                return OrderIntent.hold("llm: WAIT"
                        + (decision.getReason().isBlank() ? "" : " - " + decision.getReason()));
            }
            case CANCEL -> {
                if (!ownsActiveOrder(decision.getOrderId(), context)) {
                    return invalid(tick, "CANCEL #" + decision.getOrderId()
                            + " is not one of the agent's active orders");
                }
                return OrderIntent.cancel(decision.getOrderId(),
                        prefix(decision.getReason(), "cancel"));
            }
            case BUY -> {
                return executableOrder(decision, context, true);
            }
            case SELL -> {
                return executableOrder(decision, context, false);
            }
            default -> throw new IllegalStateException("Unhandled action " + decision.getKind());
        }
    }

    /**
     * Converts a model decision into a marketable order.
     *
     * <p>The model's price is only a hint: a BUY is repriced to {@code bestAsk}
     * and a SELL to {@code bestBid}, so the order cannot become a dead queue
     * entry. If the spread is wider than {@link #MAX_EXECUTION_SPREAD_PERCENT},
     * the order is skipped rather than paying an unreasonable spread.</p>
     */
    private OrderIntent executableOrder(LlmDecision decision, StrategyContext context,
                                        boolean buy) {
        int tick = context.getTick();
        String symbol = decision.getSymbol();
        String violation = validateProtocol(decision, context, buy, symbol);
        if (violation != null) {
            return invalid(tick, violation);
        }

        MarketDepth depth = context.getDepth(symbol);
        double price = executionPrice(context, symbol, buy);
        double spread = spreadPercent(depth);
        if (spread > MAX_EXECUTION_SPREAD_PERCENT) {
            return noteHold(tick, String.format(Locale.US,
                    "llm: %s spread %.2f%% > %.2f%%; skip aggressive fill",
                    symbol, spread, MAX_EXECUTION_SPREAD_PERCENT));
        }

        price = TradingRules.roundToCent(context.clampToBand(symbol, price));
        if (!(price > 0)) {
            return noteHold(tick, "llm: no executable price for " + symbol);
        }
        PriceBand band = context.getPriceBand(symbol);
        if (!band.isWithin(price)) {
            return noteHold(tick, String.format(Locale.US,
                    "llm: executable price %.2f outside band [%.2f, %.2f]",
                    price, band.getLimitDown(), band.getLimitUp()));
        }

        int quantity = decision.getQuantity();
        if (buy) {
            // A-share buys must be whole 100-share lots. Models often copy the
            // 50-share holding into the order; round up instead of rejecting.
            int normalized = ((quantity + TradingRules.BUY_LOT_SIZE - 1)
                    / TradingRules.BUY_LOT_SIZE) * TradingRules.BUY_LOT_SIZE;
            int affordable = context.maxAffordableBuyQuantity(price);
            quantity = Math.min(normalized, (affordable / TradingRules.BUY_LOT_SIZE)
                    * TradingRules.BUY_LOT_SIZE);
            if (quantity < TradingRules.BUY_LOT_SIZE) {
                return noteHold(tick, String.format(Locale.US,
                        "llm: insufficient cash for one lot at %.2f", price));
            }
        } else {
            quantity = Math.min(quantity,
                    context.getAccount().getAvailableShares(symbol));
            if (quantity <= 0) {
                return noteHold(tick, "llm: insufficient sellable shares of " + symbol);
            }
        }

        working = new WorkingOrder(symbol, buy, quantity,
                tick + WORKING_REQUOTE_TICKS, 0);
        String adjustment = String.format(Locale.US, " [model %.2f x%d -> exec %.2f x%d]",
                decision.getPrice(), decision.getQuantity(), price, quantity);
        return buy
                ? OrderIntent.buy(symbol, price, quantity,
                prefix(decision.getReason(), "buy") + adjustment)
                : OrderIntent.sell(symbol, price, quantity,
                prefix(decision.getReason(), "sell") + adjustment);
    }

    /**
     * @return {@code bestAsk + 1 tick} for a buy, {@code bestBid - 1 tick} for a
     *         sell; the one-tick sweep is what gets the order past a thin top
     *         level that faster agents may consume before the model responds
     */
    private double executionPrice(StrategyContext context, String symbol, boolean buy) {
        MarketDepth depth = context.getDepth(symbol);
        double tick = TradingRules.TICK_SIZE;
        double last = context.getLastPrices().get(symbol);
        if (buy) {
            return depth.hasBestAsk() ? depth.getBestAsk() + tick : last + tick;
        }
        return depth.hasBestBid() ? depth.getBestBid() - tick : last - tick;
    }

    /**
     * Keeps a resting LLM order alive: if it did not fill within a few ticks,
     * cancel and reprice it at the new touch. Without this, a model that
     * responds 0.5-1s late leaves a dead order at a price that no longer exists.
     *
     * @return intents to execute, or {@code null} when the working order is gone
     *         and normal trigger handling may continue
     */
    private List<OrderIntent> maintainWorkingOrder(StrategyContext context) {
        int tick = context.getTick();
        ActiveOrderView active = activeOrder(context, working.symbol);
        if (active == null) {
            working = null;
            return null;
        }
        if (tick < working.deadlineTick) {
            return List.of(OrderIntent.hold("llm: working order resting"));
        }
        if (working.requotes >= MAX_REQUOTES) {
            working = null;
            return List.of(OrderIntent.hold("llm: gave up requoting "
                    + active.getSymbol()));
        }

        double price = executionPrice(context, working.symbol, working.buy);
        MarketDepth depth = context.getDepth(working.symbol);
        if (spreadPercent(depth) > MAX_EXECUTION_SPREAD_PERCENT) {
            return List.of(noteHold(tick, String.format(Locale.US,
                    "llm: requote skipped, %s spread too wide", working.symbol)));
        }
        price = TradingRules.roundToCent(context.clampToBand(working.symbol, price));
        PriceBand band = context.getPriceBand(working.symbol);
        if (!(price > 0) || !band.isWithin(price)) {
            return List.of(noteHold(tick, "llm: requote price outside band for "
                    + working.symbol));
        }

        int quantity = working.quantity;
        if (working.buy) {
            int affordable = context.maxAffordableBuyQuantity(price);
            quantity = Math.min(quantity,
                    (affordable / TradingRules.BUY_LOT_SIZE) * TradingRules.BUY_LOT_SIZE);
            if (quantity < TradingRules.BUY_LOT_SIZE) {
                working = null;
                return List.of(noteHold(tick, "llm: requote skipped, insufficient cash"));
            }
        } else {
            quantity = Math.min(quantity,
                    context.getAccount().getAvailableShares(working.symbol));
            if (quantity <= 0) {
                working = null;
                return List.of(noteHold(tick, "llm: requote skipped, no sellable shares"));
            }
        }

        working.quantity = quantity;
        working.requotes++;
        working.deadlineTick = tick + WORKING_REQUOTE_TICKS;
        String rationale = String.format(Locale.US,
                "llm: requote #%d %s %s x%d @ %.2f",
                working.requotes, working.symbol, working.buy ? "BUY" : "SELL",
                quantity, price);
        List<OrderIntent> intents = new ArrayList<>(2);
        intents.add(OrderIntent.cancel(active.getOrderId(), "llm: requote"));
        intents.add(working.buy
                ? OrderIntent.buy(working.symbol, price, quantity, rationale)
                : OrderIntent.sell(working.symbol, price, quantity, rationale));
        return intents;
    }

    private static ActiveOrderView activeOrder(StrategyContext context, String symbol) {
        for (ActiveOrderView order : context.getActiveOrders()) {
            if (symbol.equals(order.getSymbol())) {
                return order;
            }
        }
        return null;
    }

    private OrderIntent noteHold(int tick, String message) {
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.NOTE, message);
        return OrderIntent.hold(message);
    }

    /**
     * Protocol-level checks only. Business rejections (cash, shares, band,
     * spread) are handled as a HOLD, not as a failure, so a forced-trading
     * prompt cannot halt an agent through three benign rejections.
     */
    private String validateProtocol(LlmDecision decision, StrategyContext context,
                                    boolean buy, String symbol) {
        if (symbol == null || symbol.isBlank()) {
            return "missing symbol";
        }
        if (!context.getLastPrices().containsKey(symbol)) {
            return "unknown symbol " + symbol;
        }
        double price = decision.getPrice();
        if (!(price > 0) || !Double.isFinite(price)) {
            return "invalid price " + price;
        }
        if (Math.abs(price * 100.0 - Math.rint(price * 100.0)) > 1e-6) {
            return "price is not a one-cent tick: " + price;
        }
        int quantity = decision.getQuantity();
        if (quantity <= 0) {
            return "quantity must be positive";
        }
        return null;
    }

    private static double spreadPercent(MarketDepth depth) {
        if (depth == null || !depth.hasBestBid() || !depth.hasBestAsk()) {
            return 0.0;
        }
        double mid = (depth.getBestBid() + depth.getBestAsk()) / 2.0;
        return mid > 0 ? (depth.getBestAsk() - depth.getBestBid()) / mid * 100.0 : 0.0;
    }

    private boolean ownsActiveOrder(long orderId, StrategyContext context) {
        for (ActiveOrderView order : context.getActiveOrders()) {
            if (order.getOrderId() == orderId) {
                return true;
            }
        }
        return false;
    }

    private OrderIntent invalid(int tick, String message) {
        fail(tick, "invalid decision: " + message);
        return OrderIntent.hold("llm: invalid decision - " + message);
    }

    private void fail(int tick, String message) {
        consecutiveFailures++;
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.ERROR,
                "consecutive=" + consecutiveFailures + " " + message);
        if (haltReason == null
                && consecutiveFailures >= settings.getMaxConsecutiveFailures()) {
            haltReason = "LLM consecutive failures reached "
                    + settings.getMaxConsecutiveFailures() + " (last: " + message + ")";
            telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.HALT, haltReason);
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return current.getClass().getSimpleName() + ": "
                + (message == null ? "(no message)" : message);
    }

    private static String prefix(String reason, String fallback) {
        return "llm: " + (reason == null || reason.isBlank() ? fallback : reason);
    }

    private static String safe(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }

    @Override
    public synchronized String getHaltReason() {
        return haltReason;
    }

    /**
     * A blocked BUY/SELL is a risk-control interception. It is kept on a
     * separate, much higher streak: a forced-trading prompt must not halt an
     * agent after three benign cash/position rejections. Only a long run of
     * blocks (at least 10) stops the agent.
     */
    @Override
    public synchronized void onRiskBlocked(int tick, String reason) {
        consecutiveRiskBlocks++;
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.ERROR,
                "risk block " + consecutiveRiskBlocks + ": " + reason);
        int limit = Math.max(10, settings.getMaxConsecutiveFailures() * 3);
        if (haltReason == null && consecutiveRiskBlocks >= limit) {
            haltReason = "LLM risk-control interceptions reached " + limit
                    + " (last: " + reason + ")";
            telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.HALT, haltReason);
        }
    }

    /**
     * Clears the failure/risk streaks only when the runner actually accepted a
     * decision. A parsed BUY that risk control then blocks never reaches this
     * method, so repeated blocks still accumulate.
     */
    @Override
    public synchronized void onIntentAccepted(int tick, OrderIntent intent) {
        consecutiveFailures = 0;
        consecutiveRiskBlocks = 0;
    }

    @Override
    public synchronized void onTickComplete(int tick, Map<String, Double> prices,
                                            Map<String, Long> volumes) {
        try {
            bars.update(tick, prices, volumes);
            if (settings.getTrigger() == LlmConfig.Trigger.KLINE
                    && LlmBarAggregator.isBarClose(settings.getKlineMinutes(), tick)) {
                closedBarTick = tick;
            }
        } catch (RuntimeException ex) {
            fail(tick, "bar aggregation: " + ex.getMessage());
        }
    }

    @Override
    public synchronized void resetRuntimeState() {
        generation++;
        pending = null;
        working = null;
        inFlight = false;
        consecutiveFailures = 0;
        consecutiveRiskBlocks = 0;
        haltReason = null;
        lastRequestTick = 0;
        closedBarTick = 0;
        lastKlineRequestBarTick = 0;
        disabledNoted = false;
        lastRequestNanos = -1L;
        heartbeatBaseNanos = nanoClock.getAsLong();
        eventPending = false;
        eventReason = null;
        bars.reset();
    }

    /**
     * @return number of consecutive failures; visible to tests
     */
    public synchronized int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    /**
     * @return number of consecutive risk-control interceptions
     */
    public synchronized int getConsecutiveRiskBlocks() {
        return consecutiveRiskBlocks;
    }

    /**
     * @return whether a request is currently in flight
     */
    public synchronized boolean isInFlight() {
        return inFlight;
    }

    /**
     * @return whether an event trigger is latched and waiting for the cooldown
     */
    public synchronized boolean isEventPending() {
        return eventPending;
    }

    /**
     * @return description of the latched event, or {@code null}
     */
    public synchronized String getEventReason() {
        return eventReason;
    }

    @Override
    public String toString() {
        return "LlmTradingStrategy[" + settings + ", failures=" + consecutiveFailures
                + ", inFlight=" + inFlight + ']';
    }

    /**
     * A model order that is being kept alive with cancel/reprice until it fills
     * or the requote budget is exhausted.
     */
    private static final class WorkingOrder {
        private final String symbol;
        private final boolean buy;
        private int quantity;
        private int deadlineTick;
        private int requotes;

        private WorkingOrder(String symbol, boolean buy, int quantity,
                             int deadlineTick, int requotes) {
            this.symbol = symbol;
            this.buy = buy;
            this.quantity = quantity;
            this.deadlineTick = deadlineTick;
            this.requotes = requotes;
        }
    }
}
