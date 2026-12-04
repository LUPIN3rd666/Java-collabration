package com.trading.llm;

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

    private final LlmSettings settings;
    private final LlmClient client;
    private final LlmTelemetry telemetry;
    private final LlmBarAggregator bars = new LlmBarAggregator();

    private LlmDecision pending;
    private boolean inFlight;
    private long generation;
    private int consecutiveFailures;
    private int consecutiveRiskBlocks;
    private String haltReason;
    private int lastRequestTick;
    private int closedBarTick;
    private int lastKlineRequestBarTick;
    private boolean disabledNoted;

    public LlmTradingStrategy(LlmSettings settings, LlmClient client, LlmTelemetry telemetry) {
        this.settings = settings;
        this.client = client;
        this.telemetry = telemetry;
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
            return List.of(toIntent(decision, context));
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
        if (tick - lastRequestTick < settings.getMinIntervalTicks()) {
            return false;
        }
        if (settings.getTrigger() == LlmConfig.Trigger.KLINE) {
            // Bars are closed in onTickComplete(); request on the following
            // decision tick using the complete tick volume of the closed bar.
            return closedBarTick > lastKlineRequestBarTick;
        }
        return true;
    }

    private void request(StrategyContext context) {
        LlmPrompt prompt = LlmPromptBuilder.build(context, settings, bars);
        int tick = context.getTick();
        if (settings.getTrigger() == LlmConfig.Trigger.KLINE) {
            lastKlineRequestBarTick = closedBarTick;
        }
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.REQUEST,
                settings.isLogPayload()
                        ? "prompt chars=" + prompt.length() + "\n"
                        + "[SYSTEM]\n" + prompt.getSystemPrompt()
                        + "\n[USER]\n" + prompt.getUserPrompt()
                        : "prompt chars=" + prompt.length() + " (payload logging off)");

        long requestGeneration = generation;
        inFlight = true;
        lastRequestTick = tick;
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
                String symbol = decision.getSymbol();
                String violation = validateOrder(decision, context, true, symbol);
                if (violation != null) {
                    return invalid(tick, violation);
                }
                return OrderIntent.buy(symbol, decision.getPrice(), decision.getQuantity(),
                        prefix(decision.getReason(), "buy"));
            }
            case SELL -> {
                String symbol = decision.getSymbol();
                String violation = validateOrder(decision, context, false, symbol);
                if (violation != null) {
                    return invalid(tick, violation);
                }
                return OrderIntent.sell(symbol, decision.getPrice(), decision.getQuantity(),
                        prefix(decision.getReason(), "sell"));
            }
            default -> throw new IllegalStateException("Unhandled action " + decision.getKind());
        }
    }

    private String validateOrder(LlmDecision decision, StrategyContext context,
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
        PriceBand band = context.getPriceBand(symbol);
        if (!band.isWithin(price)) {
            return String.format(Locale.US,
                    "price %.2f outside band [%.2f, %.2f]", price,
                    band.getLimitDown(), band.getLimitUp());
        }
        int quantity = decision.getQuantity();
        if (quantity <= 0) {
            return "quantity must be positive";
        }
        if (buy) {
            if (quantity % TradingRules.BUY_LOT_SIZE != 0) {
                return "buy quantity must be a multiple of " + TradingRules.BUY_LOT_SIZE;
            }
            if (context.maxAffordableBuyQuantity(price) < quantity) {
                return "insufficient cash for " + quantity + " shares";
            }
        } else if (context.getAccount().getAvailableShares(symbol) < quantity) {
            return "insufficient sellable shares of " + symbol;
        }
        return null;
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
     * A blocked BUY/SELL is a risk-control interception. Counting it toward the
     * same threshold satisfies the requirement that repeated risk blocks halt
     * an LLM agent instead of retrying forever.
     */
    @Override
    public synchronized void onRiskBlocked(int tick, String reason) {
        consecutiveFailures++;
        consecutiveRiskBlocks++;
        telemetry.publish(tick, settings.getAgentId(), LlmTelemetry.Type.ERROR,
                "risk block " + consecutiveRiskBlocks
                        + " (consecutive failures " + consecutiveFailures + "): " + reason);
        if (haltReason == null
                && (consecutiveRiskBlocks >= settings.getMaxConsecutiveFailures()
                || consecutiveFailures >= settings.getMaxConsecutiveFailures())) {
            haltReason = "LLM risk-control interceptions reached "
                    + settings.getMaxConsecutiveFailures() + " (last: " + reason + ")";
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
        inFlight = false;
        consecutiveFailures = 0;
        consecutiveRiskBlocks = 0;
        haltReason = null;
        lastRequestTick = 0;
        closedBarTick = 0;
        lastKlineRequestBarTick = 0;
        disabledNoted = false;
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

    @Override
    public String toString() {
        return "LlmTradingStrategy[" + settings + ", failures=" + consecutiveFailures
                + ", inFlight=" + inFlight + ']';
    }
}
