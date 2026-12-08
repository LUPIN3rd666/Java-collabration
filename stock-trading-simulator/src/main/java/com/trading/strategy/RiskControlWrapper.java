package com.trading.strategy;

import com.trading.config.RiskControlConfig;
import com.trading.engine.MatchingEngineListener;
import com.trading.model.Account;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.Trade;
import com.trading.model.TradingRules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Risk-control decorator for any {@link TradingStrategy}.
 *
 * <p>The wrapper sits between the simulation loop and the underlying strategy.
 * It never talks to the engine directly: it receives an {@link OrderIntent},
 * applies four independent rules and returns either the original intent or a
 * {@link OrderIntent#hold(String) HOLD} with a short reason. This keeps the
 * engine untouched and lets the decorator wrap random, momentum, mean-reversion
 * or a future LLM strategy without changing it.</p>
 *
 * <h2>Rules, in order of precedence</h2>
 * <ol>
 *   <li><strong>Stop loss</strong> (overrides the child and the other rules):
 *       when the last price is below the position's average cost by at least
 *       {@code stopLossPercent}, sell every sellable share at the best bid (or
 *       the last price when the bid side is empty). T+1-locked shares cannot be
 *       sold; in that case the wrapper returns a HOLD explaining the lock.</li>
 *   <li><strong>Trading cooldown</strong>: after a fill, all child orders are
 *       blocked for {@code cooldownTicks}; additionally no more than
 *       {@code maxFillsPerWindow} fills are allowed in
 *       {@code fillWindowTicks}. Measured in simulation ticks, not wall-clock
 *       time, so a fast run is deterministic.</li>
 *   <li><strong>Total position cap</strong>: an accepted buy may not push total
 *       stock exposure above {@code maxTotalPositionPercent} of equity.</li>
 *   <li><strong>Single-symbol cap</strong>: an accepted buy may not push one
 *       symbol's exposure above {@code maxSymbolPositionPercent} of equity.</li>
 * </ol>
 *
 * <p>Only buys are checked against the caps; sells always pass, because
 * blocking a sell would keep the account over the limit. The wrapper evaluates
 * a batch sequentially, so two buys that are individually under a cap cannot
 * together breach it.</p>
 *
 * <h2>Fill tracking</h2>
 * <p>The wrapper implements {@link MatchingEngineListener} and the bootstrap
 * registers it on the engine, so it sees exactly the fills of its own agent.
 * Fill ticks are kept in a small in-memory deque; there is no file access and no
 * polling. If the wrapper is used outside the simulation runner without
 * listener registration, the cooldown simply never triggers.</p>
 *
 * <p>The decorator is stateless with respect to market data: it only stores the
 * fill ticks of one agent. The account snapshot arrives through
 * {@link StrategyContext#getAccount()}, which already contains the weighted
 * average cost maintained by {@link Account}.</p>
 */
public final class RiskControlWrapper implements TradingStrategy, MatchingEngineListener {

    /** Upper bound of the in-memory fill deque; older entries are irrelevant. */
    private static final int MAX_TRACKED_FILLS = 64;

    /** Tolerance for percent comparisons, in currency units. */
    private static final double EPSILON = 0.01;

    private final String agentId;
    private final TradingStrategy delegate;
    private final RiskControlConfig config;

    /** Ticks at which this agent's orders were filled, oldest first. */
    private final Deque<Integer> fillTicks = new ArrayDeque<>();

    /** Tick of the most recent fill, or {@code -1} when none has happened. */
    private int lastFillTick = -1;

    /** Last simulation tick observed in {@link #decideAll(StrategyContext)}. */
    private volatile int lastSeenTick;

    /**
     * @param agentId  id of the agent owning this wrapper; used to filter fills
     * @param delegate the strategy being protected
     * @param config   immutable risk parameters, cached at start-up
     */
    public RiskControlWrapper(String agentId, TradingStrategy delegate,
                              RiskControlConfig config) {
        if (agentId == null || agentId.isBlank()) {
            throw new IllegalArgumentException("Risk control needs an agent id.");
        }
        this.agentId = agentId;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.config = Objects.requireNonNull(config, "config");
    }

    @Override
    public String getName() {
        return "risk(" + delegate.getName() + ")";
    }

    /**
     * Forwards a strategy's requote/cancel request through the decorator.
     */
    @Override
    public boolean shouldCancelOwnOrders(int tick) {
        return delegate.shouldCancelOwnOrders(tick);
    }

    /**
     * Forwards a strategy-owned halt (for example an LLM failure threshold)
     * through the decorator so the runner still sees it.
     */
    @Override
    public String getHaltReason() {
        return delegate.getHaltReason();
    }

    @Override
    public void onIntentAccepted(int tick, OrderIntent intent) {
        delegate.onIntentAccepted(tick, intent);
    }

    /**
     * Clears fill/cooldown state so a second run starts without inherited
     * anti-churn state; the wrapped strategy is reset as well.
     */
    @Override
    public synchronized void resetRuntimeState() {
        fillTicks.clear();
        lastFillTick = -1;
        lastSeenTick = 0;
        delegate.resetRuntimeState();
    }

    /**
     * Single-intent variant required by the interface. It returns the first
     * actionable intent produced by {@link #decideAll(StrategyContext)}.
     */
    @Override
    public OrderIntent decide(StrategyContext context) {
        List<OrderIntent> intents = decideAll(context);
        if (intents.isEmpty()) {
            return OrderIntent.hold("risk: no intents");
        }
        for (OrderIntent intent : intents) {
            if (intent.isOrder()) {
                return intent;
            }
        }
        return intents.get(0);
    }

    /**
     * Applies the four rules to every intent produced by the child strategy.
     * The result has one entry per child intent; a blocked intent is replaced
     * by a HOLD whose rationale names the rule and the numbers behind it.
     */
    @Override
    public List<OrderIntent> decideAll(StrategyContext context) {
        Objects.requireNonNull(context, "context");

        if (!config.isEnabled()) {
            return delegate.decideAll(context);
        }

        int tick = Math.max(context.getTick(), lastSeenTick);
        lastSeenTick = tick;
        prune(tick);

        // 1. Stop loss overrides everything else.
        List<OrderIntent> stopLoss = stopLossIntents(context);
        if (!stopLoss.isEmpty()) {
            return List.copyOf(stopLoss);
        }

        List<OrderIntent> childIntents = delegate.decideAll(context);
        if (childIntents == null || childIntents.isEmpty()) {
            return List.of(OrderIntent.hold("risk: delegate returned no intents"));
        }

        Account account = context.getAccount();
        Map<String, Double> prices = context.getLastPrices();
        double equity = account.getEquity(prices);

        // Projected exposure starts from the current account plus buy orders
        // that are already resting, then grows or shrinks as intents pass the
        // checks. Without the pending-buy part, the same bull signal could
        // stack a new order every tick until the engine runs out of cash.
        double projectedTotal = Math.max(0.0, equity - account.getTotalCash())
                + context.getOpenBuyNotional();
        Map<String, Double> projectedSymbol = initialSymbolExposure(account, context);
        for (Map.Entry<String, Double> entry : context.getOpenBuyNotionalBySymbol().entrySet()) {
            projectedSymbol.merge(entry.getKey(), entry.getValue(), Double::sum);
        }

        String cooldown = cooldownReason(tick);
        List<OrderIntent> result = new ArrayList<>(childIntents.size());

        for (OrderIntent intent : childIntents) {
            if (intent == null) {
                result.add(OrderIntent.hold("risk: delegate returned a null intent"));
                continue;
            }
            if (!intent.isOrder()) {
                result.add(intent);
                continue;
            }

            // 2. Anti-churn cooldown.
            if (cooldown != null) {
                notifyRiskBlocked(tick, cooldown);
                result.add(OrderIntent.hold(cooldown));
                continue;
            }

            double notional = intent.getPrice() * intent.getQuantity();

            if (intent.getAction() == Action.BUY) {
                // 3 and 4: total and per-symbol position caps.
                String violation = positionCapViolation(intent, equity,
                        projectedTotal, projectedSymbol);
                if (violation != null) {
                    notifyRiskBlocked(tick, violation);
                    result.add(OrderIntent.hold(violation));
                    continue;
                }
                projectedTotal += notional;
                projectedSymbol.merge(intent.getSymbol(), notional, Double::sum);
            } else {
                // Sells reduce risk and are always allowed; update the
                // projection so a later buy in the same batch sees the room.
                projectedTotal = Math.max(0.0, projectedTotal - notional);
                double current = projectedSymbol.getOrDefault(intent.getSymbol(), 0.0);
                projectedSymbol.put(intent.getSymbol(), Math.max(0.0, current - notional));
            }
            result.add(intent);
        }

        return List.copyOf(result);
    }

    // ------------------------------------------------------------------
    // Rule 1: stop loss
    // ------------------------------------------------------------------

    private List<OrderIntent> stopLossIntents(StrategyContext context) {
        if (!(config.getStopLossPercent() > 0)) {
            return List.of();
        }

        Account account = context.getAccount();
        List<OrderIntent> intents = new ArrayList<>();
        List<String> locked = new ArrayList<>();

        for (String symbol : context.getSymbols()) {
            double averageCost = account.getAverageCost(symbol);
            Double lastPrice = context.getLastPrices().get(symbol);
            if (!(averageCost > 0) || lastPrice == null || !(lastPrice > 0)) {
                continue;
            }

            double pnlPercent = (lastPrice - averageCost) / averageCost * 100.0;
            if (pnlPercent > -config.getStopLossPercent()) {
                continue;
            }

            int sellable = account.getAvailableShares(symbol);
            if (sellable <= 0) {
                // A resting sell order or T+1 lock explains why the position
                // cannot be liquidated right now. They are different states and
                // should not be reported as the same reason.
                String reason = account.getFrozenShares(symbol) > 0
                        ? "sell order resting"
                        : "T+1 locked";
                locked.add(String.format(Locale.US, "%s %+.2f%% (%s)",
                        symbol, pnlPercent, reason));
                continue;
            }

            double price = stopLossPrice(context, symbol);
            intents.add(OrderIntent.sell(symbol, price, sellable,
                    String.format(Locale.US,
                            "stop-loss %s %+.2f%% (cost %.2f, last %.2f)",
                            symbol, pnlPercent, averageCost, lastPrice)));
        }

        if (!locked.isEmpty()) {
            // Do not let the child add risk while a losing position cannot be
            // exited because of T+1 or an already resting order.
            intents.add(OrderIntent.hold("risk: stop-loss waiting: "
                    + String.join(", ", locked)));
        }
        return intents;
    }

    private double stopLossPrice(StrategyContext context, String symbol) {
        MarketDepth depth = context.getDepth(symbol);
        double lastPrice = context.getLastPrices().get(symbol);
        double raw = depth.hasBestBid() ? depth.getBestBid() : lastPrice;
        double price = TradingRules.roundToCent(context.clampToBand(symbol, raw));
        return Math.max(0.01, price);
    }

    // ------------------------------------------------------------------
    // Rules 3 and 4: position caps
    // ------------------------------------------------------------------

    private String positionCapViolation(OrderIntent intent, double equity,
                                        double projectedTotal,
                                        Map<String, Double> projectedSymbol) {
        if (!(equity > 0)) {
            return "risk: non-positive equity, buy blocked";
        }

        double notional = intent.getPrice() * intent.getQuantity();
        double totalLimit = equity * config.getMaxTotalPositionPercent() / 100.0;
        double postTotal = projectedTotal + notional;
        if (postTotal > totalLimit + EPSILON) {
            return String.format(Locale.US,
                    "risk: total position %.1f%% > %.1f%% cap (post-fill %.2f of equity %.2f)",
                    postTotal / equity * 100.0,
                    config.getMaxTotalPositionPercent(), postTotal, equity);
        }

        double symbolValue = projectedSymbol.getOrDefault(intent.getSymbol(), 0.0);
        double postSymbol = symbolValue + notional;
        double symbolLimit = equity * config.getMaxSymbolPositionPercent() / 100.0;
        if (postSymbol > symbolLimit + EPSILON) {
            return String.format(Locale.US,
                    "risk: %s position %.1f%% > %.1f%% cap (post-fill %.2f)",
                    intent.getSymbol(), postSymbol / equity * 100.0,
                    config.getMaxSymbolPositionPercent(), postSymbol);
        }
        return null;
    }

    private static Map<String, Double> initialSymbolExposure(Account account,
                                                             StrategyContext context) {
        Map<String, Double> values = new HashMap<>();
        for (String symbol : context.getSymbols()) {
            Double price = context.getLastPrices().get(symbol);
            values.put(symbol, price == null ? 0.0 : account.getTotalShares(symbol) * price);
        }
        return values;
    }

    // ------------------------------------------------------------------
    // Rule 2: cooldown
    // ------------------------------------------------------------------

    @Override
    public void onOrderAccepted(Order order) {
        if (delegate instanceof MatchingEngineListener listener) {
            listener.onOrderAccepted(order);
        }
    }

    @Override
    public void onOrderCancelled(Order order) {
        if (delegate instanceof MatchingEngineListener listener) {
            listener.onOrderCancelled(order);
        }
    }

    @Override
    public void onPriceChanged(String symbol, double newPrice) {
        if (delegate instanceof MatchingEngineListener listener) {
            listener.onPriceChanged(symbol, newPrice);
        }
    }

    @Override
    public void onTrade(Trade trade) {
        // A wrapped stateful strategy (for example GridStrategy) needs the same
        // events even though only the outer decorator is registered on the engine.
        if (delegate instanceof MatchingEngineListener listener) {
            listener.onTrade(trade);
        }
        if (trade == null) {
            return;
        }
        boolean involved = agentId.equals(trade.getBuyerId())
                || agentId.equals(trade.getSellerId());
        if (!involved) {
            return;
        }
        synchronized (this) {
            int tick = Math.max(0, lastSeenTick);
            fillTicks.addLast(tick);
            lastFillTick = Math.max(lastFillTick, tick);
            while (fillTicks.size() > MAX_TRACKED_FILLS) {
                fillTicks.removeFirst();
            }
        }
    }

    private synchronized void prune(int tick) {
        int cutoff = tick - config.getFillWindowTicks();
        while (!fillTicks.isEmpty() && fillTicks.peekFirst() <= cutoff) {
            fillTicks.removeFirst();
        }
    }

    /**
     * Lets a risk-aware child (the LLM agent) count a blocked intent toward its
     * own failure/halt threshold. Local strategies simply do not implement the
     * callback.
     */
    private void notifyRiskBlocked(int tick, String reason) {
        if (delegate instanceof RiskBlockAware aware) {
            aware.onRiskBlocked(tick, reason);
        }
    }

    /**
     * @return a rationale when trading is currently cooling down, or {@code null}
     */
    private synchronized String cooldownReason(int tick) {
        if (config.getCooldownTicks() > 0 && lastFillTick >= 0
                && tick - lastFillTick < config.getCooldownTicks()) {
            return String.format(Locale.US,
                    "risk: cooldown, last fill at tick %d (wait %d ticks)",
                    lastFillTick, config.getCooldownTicks());
        }
        if (fillTicks.size() >= config.getMaxFillsPerWindow()) {
            return String.format(Locale.US,
                    "risk: %d fills in last %d ticks (limit %d), trading paused",
                    fillTicks.size(), config.getFillWindowTicks(),
                    config.getMaxFillsPerWindow());
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public String getAgentId() {
        return agentId;
    }

    public TradingStrategy getDelegate() {
        return delegate;
    }

    public RiskControlConfig getConfig() {
        return config;
    }

    /**
     * @return number of fills currently inside the sliding window; useful in
     *         tests and diagnostics
     */
    public synchronized int getTrackedFillCount() {
        return fillTicks.size();
    }

    @Override
    public String toString() {
        return "RiskControlWrapper[" + agentId + " -> " + delegate.getName()
                + ", " + config + ']';
    }
}
