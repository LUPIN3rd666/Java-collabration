package com.trading.strategy;

import com.trading.engine.MatchingEngineListener;
import com.trading.model.MarketDepth;
import com.trading.model.Order;
import com.trading.model.Trade;
import com.trading.model.TradingRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adaptive step-grid strategy.
 *
 * <p>For every symbol the first observed price becomes the grid base. Grid
 * spacing is no longer a fixed percentage: in the adaptive mode it is</p>
 *
 * <pre>
 * step = clamp(max(tickSize * tickMultiple, ATR * atrMultiplier),
 *              base * minStepPercent, base * maxStepPercent)
 * </pre>
 *
 * <p>ATR is the mean absolute one-tick price change over the last
 * {@code atrPeriod} ticks. In a low-volatility market this collapses to a few
 * ticks, so the grid actually gets crossed instead of waiting for a 1% move.</p>
 *
 * <p>Orders are placed at the grid line but clamped to within one tick of the
 * current touch: a buy never sits more than one tick below {@code bestBid} and
 * never crosses {@code bestAsk}; a sell is symmetric. That keeps the order
 * close enough to the book to fill in a thin market while remaining passive.</p>
 *
 * <p>Only <strong>one active grid order per symbol</strong> is kept. The
 * strategy implements {@link MatchingEngineListener} so it can advance its
 * last-traded level on fills.</p>
 */
public final class GridStrategy implements TradingStrategy, MatchingEngineListener {

    public static final String NAME = "grid";

    /** Set {@code -Dstrategy.debug.signals=true} to print signal diagnostics. */
    private static final boolean DEBUG_SIGNALS = Boolean.getBoolean("strategy.debug.signals");

    private final String agentId;
    private final int quantity;
    private final double maxStepPercent;
    private final int maxLevels;
    private final double lowerPercent;
    private final double upperPercent;
    private final int atrPeriod;
    private final double atrMultiplier;
    private final int tickMultiple;
    private final double minStepPercent;
    private final boolean adaptiveStep;
    private final int requoteTicks;
    private final double maxCashFraction;

    private final Map<String, SymbolGrid> grids = new HashMap<>();
    private final Map<Long, PendingOrder> pendingByOrderId = new HashMap<>();
    private final Map<String, Integer> intendedLevelBySymbol = new HashMap<>();
    private final Map<String, Integer> placedTickBySymbol = new HashMap<>();
    private int lastDebugTick = -5;

    @Override
    public synchronized void resetRuntimeState() {
        grids.clear();
        pendingByOrderId.clear();
        intendedLevelBySymbol.clear();
        placedTickBySymbol.clear();
        lastDebugTick = -5;
    }

    /**
     * Legacy fixed-percent constructor used by unit tests and old callers.
     */
    public GridStrategy(String agentId, int quantity, double stepPercent, int maxLevels) {
        this(agentId, quantity, stepPercent, maxLevels,
                com.trading.config.StrategyParameters.DEFAULT_GRID_LOWER_PERCENT,
                com.trading.config.StrategyParameters.DEFAULT_GRID_UPPER_PERCENT);
    }

    /**
     * Legacy fixed-percent constructor used by unit tests and old callers.
     */
    public GridStrategy(String agentId, int quantity, double stepPercent, int maxLevels,
                        double lowerPercent, double upperPercent) {
        this(agentId, quantity, stepPercent, maxLevels, lowerPercent, upperPercent,
                0, 0.0, 0, 0.0);
    }

    /**
     * @param agentId         owner id, used to filter engine events
     * @param quantity        shares per grid order, a positive 100-share multiple
     * @param maxStepPercent  maximum grid spacing as a percent of the base price
     * @param maxLevels       maximum absolute level away from the base
     * @param atrPeriod       ticks in the ATR estimate; 0 disables the ATR term
     * @param atrMultiplier   ATR multiplier, e.g. 1.0
     * @param tickMultiple    minimum spacing in ticks, e.g. 3
     * @param minStepPercent  minimum spacing as a percent of the base price
     */
    public GridStrategy(String agentId, int quantity, double maxStepPercent, int maxLevels,
                        double lowerPercent, double upperPercent,
                        int atrPeriod, double atrMultiplier, int tickMultiple,
                        double minStepPercent) {
        this(agentId, quantity, maxStepPercent, maxLevels, lowerPercent, upperPercent,
                atrPeriod, atrMultiplier, tickMultiple, minStepPercent, 0, 1.0);
    }

    /**
     * @param requoteTicks cancel a resting grid order after this many ticks and
     *                     place it again at the current touch; 0 disables it
     * @param maxCashFraction maximum share of available cash one grid buy may
     *                        consume, in (0, 1]; prevents an expensive symbol
     *                        from eating the whole grid budget
     */
    public GridStrategy(String agentId, int quantity, double maxStepPercent, int maxLevels,
                        double lowerPercent, double upperPercent,
                        int atrPeriod, double atrMultiplier, int tickMultiple,
                        double minStepPercent, int requoteTicks, double maxCashFraction) {
        if (agentId == null || agentId.isBlank()) {
            throw new IllegalArgumentException("Grid strategy needs an agent id.");
        }
        if (quantity < TradingRules.BUY_LOT_SIZE
                || quantity % TradingRules.BUY_LOT_SIZE != 0) {
            throw new IllegalArgumentException(
                    "Grid quantity must be a positive 100-share multiple: " + quantity);
        }
        if (!(maxStepPercent > 0) || maxStepPercent >= 100 || !Double.isFinite(maxStepPercent)) {
            throw new IllegalArgumentException(
                    "Grid max step percent must be in (0, 100): " + maxStepPercent);
        }
        if (maxLevels < 1) {
            throw new IllegalArgumentException("Grid max levels must be >= 1: " + maxLevels);
        }
        if (!(lowerPercent >= -100) || lowerPercent >= 0 || !Double.isFinite(lowerPercent)) {
            throw new IllegalArgumentException(
                    "Grid lower percent must be in [-100, 0): " + lowerPercent);
        }
        if (!(upperPercent > 0) || upperPercent > 100 || !Double.isFinite(upperPercent)) {
            throw new IllegalArgumentException(
                    "Grid upper percent must be in (0, 100]: " + upperPercent);
        }
        if (lowerPercent >= upperPercent) {
            throw new IllegalArgumentException(
                    "Grid lower percent must be below upper percent: "
                            + lowerPercent + " >= " + upperPercent);
        }
        if (atrPeriod < 0 || atrPeriod > 10_000) {
            throw new IllegalArgumentException("Grid ATR period must be in [0, 10000]: "
                    + atrPeriod);
        }
        if (!(atrMultiplier >= 0) || !Double.isFinite(atrMultiplier)) {
            throw new IllegalArgumentException("Grid ATR multiplier must be >= 0: "
                    + atrMultiplier);
        }
        if (tickMultiple < 0) {
            throw new IllegalArgumentException("Grid tick multiple must be >= 0: "
                    + tickMultiple);
        }
        if (!(minStepPercent >= 0) || minStepPercent >= maxStepPercent
                || !Double.isFinite(minStepPercent)) {
            throw new IllegalArgumentException("Grid min step percent must be in [0, maxStep): "
                    + minStepPercent);
        }
        if (requoteTicks < 0) {
            throw new IllegalArgumentException("Grid requote ticks must be >= 0: "
                    + requoteTicks);
        }
        if (!(maxCashFraction > 0) || maxCashFraction > 1 || !Double.isFinite(maxCashFraction)) {
            throw new IllegalArgumentException("Grid max cash fraction must be in (0, 1]: "
                    + maxCashFraction);
        }
        this.agentId = agentId;
        this.quantity = quantity;
        this.maxStepPercent = maxStepPercent;
        this.maxLevels = maxLevels;
        this.lowerPercent = lowerPercent;
        this.upperPercent = upperPercent;
        this.atrPeriod = atrPeriod;
        this.atrMultiplier = atrMultiplier;
        this.tickMultiple = tickMultiple;
        this.minStepPercent = minStepPercent;
        this.adaptiveStep = atrPeriod > 0 || tickMultiple > 0;
        this.requoteTicks = requoteTicks;
        this.maxCashFraction = maxCashFraction;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public OrderIntent decide(StrategyContext context) {
        List<OrderIntent> intents = decideAll(context);
        for (OrderIntent intent : intents) {
            if (intent.isOrder()) {
                return intent;
            }
        }
        return intents.isEmpty()
                ? OrderIntent.hold("grid: no action")
                : intents.get(0);
    }

    @Override
    public List<OrderIntent> decideAll(StrategyContext context) {
        List<OrderIntent> intents = new ArrayList<>();
        String holdReason = null;
        double availableCash = context.getAccount().getAvailableCash();
        boolean debug = DEBUG_SIGNALS && context.getTick() - lastDebugTick >= 5;

        for (String symbol : context.getSymbols()) {
            double lastPrice = context.getLastPrices().get(symbol);
            SymbolGrid grid = grids.computeIfAbsent(symbol,
                    ignored -> new SymbolGrid(lastPrice, maxStepPercent, minStepPercent,
                            atrPeriod, atrMultiplier, tickMultiple, adaptiveStep));
            // ATR needs history; the grid is created on tick 1 when there is
            // only the opening price. Keep refreshing the spacing until the
            // first fill, then freeze it so the level map stays consistent.
            grid.refreshSpacing(context.getPriceHistory().getOrDefault(symbol, List.of()));

            int level = grid.levelOf(lastPrice);
            double gridLine = normalize(context, symbol, grid.priceFor(level));
            MarketDepth depth = context.getDepth(symbol);
            if (debug) {
                System.out.printf(Locale.US,
                        "[GRID %s] t=%d %s last=%.2f base=%.2f step=%.3f atr=%.3f "
                                + "level=%d lastLevel=%d line=%.2f bid=%s ask=%s "
                                + "pending=%s active=%s shares=%d cash=%.2f%n",
                        agentId, context.getTick(), symbol, lastPrice, grid.basePrice, grid.step,
                        grid.atr, level, grid.lastTradedLevel, gridLine,
                        depth.hasBestBid() ? String.format(Locale.US, "%.2f", depth.getBestBid())
                                : "-",
                        depth.hasBestAsk() ? String.format(Locale.US, "%.2f", depth.getBestAsk())
                                : "-",
                        grid.hasPendingOrder(),
                        context.getActiveOrderSymbols().contains(symbol),
                        context.getAccount().getAvailableShares(symbol),
                        context.getAccount().getAvailableCash());
            }

            if (context.getActiveOrderSymbols().contains(symbol)) {
                ActiveOrderView stale = activeOrder(context, symbol);
                int placedTick = placedTickBySymbol.getOrDefault(symbol, Integer.MIN_VALUE);
                boolean lineMoved = stale != null
                        && Math.abs(stale.getPrice() - gridLine) >= grid.step * 0.9;
                boolean aged = stale != null && requoteTicks > 0
                        && placedTick != Integer.MIN_VALUE
                        && context.getTick() - placedTick >= requoteTicks;
                // A resting grid order that is now a full step away from the
                // current grid line is requoted instead of blocking the grid
                // forever in a moving market. A quiet book also gets a periodic
                // requote so the order does not sit at a stale touch.
                if (stale != null && (lineMoved || aged)) {
                    intents.add(OrderIntent.cancel(stale.getOrderId(),
                            String.format(Locale.US,
                                    "grid %s: requote (order %.2f, line %.2f, age %d)",
                                    symbol, stale.getPrice(), gridLine,
                                    context.getTick() - placedTick)));
                    continue;
                }
            }
            if (grid.hasPendingOrder()) {
                holdReason = "grid " + symbol + ": order already resting";
                continue;
            }
            if (context.getActiveOrderSymbols().contains(symbol)) {
                holdReason = "grid " + symbol + ": order already resting";
                continue;
            }

            if (Math.abs(level) > maxLevels) {
                holdReason = String.format(Locale.US,
                        "grid %s: level %d outside max +/-%d", symbol, level, maxLevels);
                continue;
            }
            if (level == grid.lastTradedLevel) {
                holdReason = String.format(Locale.US,
                        "grid %s: inside current grid (last %.2f, step %.3f)",
                        symbol, lastPrice, grid.step);
                continue;
            }

            boolean buy = level < grid.lastTradedLevel;
            double price = normalize(context, symbol,
                    touchPrice(context, symbol, buy, gridLine));
            if (price < 0.01) {
                continue;
            }

            double lowerBound = grid.basePrice * (1.0 + lowerPercent / 100.0);
            double upperBound = grid.basePrice * (1.0 + upperPercent / 100.0);
            if (price < lowerBound - 1e-9 || price > upperBound + 1e-9) {
                holdReason = String.format(Locale.US,
                        "grid %s: price %.2f outside [%.2f, %.2f]",
                        symbol, price, lowerBound, upperBound);
                continue;
            }

            if (buy) {
                double reservation = price * quantity
                        * context.getFeeSchedule().buyerReservationFactor();
                if (availableCash + 1e-9 < reservation) {
                    holdReason = "grid " + symbol + ": insufficient cash for one grid";
                    continue;
                }
                if (reservation > availableCash * maxCashFraction + 1e-9) {
                    holdReason = String.format(Locale.US,
                            "grid %s: one lot %.2f exceeds %.0f%% of cash %.2f",
                            symbol, reservation, maxCashFraction * 100.0, availableCash);
                    continue;
                }
                availableCash -= reservation;
            } else if (context.getAccount().getAvailableShares(symbol) <= 0) {
                holdReason = "grid " + symbol + ": insufficient shares for one grid";
                continue;
            }
            int orderQuantity = buy ? quantity
                    : Math.min(quantity, context.getAccount().getAvailableShares(symbol));

            String rationale = String.format(Locale.US,
                    "grid %s level %d (base %.2f, step %.3f/atr %.3f, line %.2f) -> %s %d at %.2f",
                    symbol, level, grid.basePrice, grid.step, grid.atr, gridLine,
                    buy ? "BUY" : "SELL", orderQuantity, price);
            intendedLevelBySymbol.put(symbol, level);
            placedTickBySymbol.put(symbol, context.getTick());
            intents.add(buy
                    ? OrderIntent.buy(symbol, price, orderQuantity, rationale)
                    : OrderIntent.sell(symbol, price, orderQuantity, rationale));
        }

        if (debug) {
            lastDebugTick = context.getTick();
        }
        if (intents.isEmpty()) {
            return List.of(OrderIntent.hold(holdReason == null
                    ? "grid: no action" : holdReason));
        }
        return List.copyOf(intents);
    }

    /**
     * Places the order one tick inside the touch without crossing the spread:
     * a buy at {@code max(gridLine, bestBid + tick)} capped at
     * {@code bestAsk - tick}; a sell is symmetric. This gives the order price
     * priority over the resting touch while staying passive, which matters in a
     * thin book where a quote one tick behind the bid would never fill.
     */
    static double touchPrice(StrategyContext context, String symbol, boolean buy,
                             double gridLine) {
        MarketDepth depth = context.getDepth(symbol);
        double tick = TradingRules.TICK_SIZE;
        double last = context.getLastPrices().get(symbol);
        double bid = depth.hasBestBid() ? depth.getBestBid() : last - tick;
        double ask = depth.hasBestAsk() ? depth.getBestAsk() : last + tick;
        if (buy) {
            double price = Math.max(gridLine, bid + tick);
            return Math.min(price, ask - tick);
        }
        double price = Math.min(gridLine, ask - tick);
        return Math.max(price, bid + tick);
    }

    private static ActiveOrderView activeOrder(StrategyContext context, String symbol) {
        for (ActiveOrderView order : context.getActiveOrders()) {
            if (symbol.equals(order.getSymbol())) {
                return order;
            }
        }
        return null;
    }

    /**
     * @return mean absolute one-tick change over the last {@code period}
     *         intervals; 0 when there is not enough history
     */
    static double averageTrueRange(List<Double> history, int period) {
        if (history == null || period < 1 || history.size() < 2) {
            return 0.0;
        }
        int from = Math.max(1, history.size() - period);
        double sum = 0.0;
        int count = 0;
        for (int i = from; i < history.size(); i++) {
            Double previous = history.get(i - 1);
            Double current = history.get(i);
            if (previous == null || current == null) {
                continue;
            }
            sum += Math.abs(current - previous);
            count++;
        }
        return count == 0 ? 0.0 : sum / count;
    }

    // ------------------------------------------------------------------
    // MatchingEngineListener: track own grid orders
    // ------------------------------------------------------------------

    @Override
    public void onOrderAccepted(Order order) {
        if (!agentId.equals(order.getTraderId())) {
            return;
        }
        SymbolGrid grid = grids.get(order.getSymbol());
        if (grid == null || grid.hasPendingOrder()) {
            return;
        }
        // The touch-adjusted order price may differ from the grid line, so use
        // the level captured when the intent was created.
        Integer intended = intendedLevelBySymbol.remove(order.getSymbol());
        int level = intended != null ? intended : grid.levelOf(order.getPrice());
        PendingOrder pending = new PendingOrder(order, level);
        grid.pendingOrder = pending;
        grid.levelStates.put(level, LevelState.PENDING);
        pendingByOrderId.put(order.getId(), pending);
    }

    @Override
    public void onTrade(Trade trade) {
        PendingOrder pending = pendingFor(trade);
        if (pending == null) {
            return;
        }
        SymbolGrid grid = grids.get(pending.order.getSymbol());
        if (grid == null) {
            return;
        }

        // Any execution makes this level "traded"; a partial fill keeps the
        // order as pending until it is fully filled or cancelled.
        grid.frozen = true;
        grid.lastTradedLevel = pending.level;
        grid.levelStates.put(pending.level, LevelState.FILLED);
        if (pending.order.getRemainingQuantity() == 0) {
            grid.pendingOrder = null;
            pendingByOrderId.remove(pending.order.getId());
            placedTickBySymbol.remove(pending.order.getSymbol());
        }
    }

    @Override
    public void onOrderCancelled(Order order) {
        PendingOrder pending = pendingByOrderId.remove(order.getId());
        if (pending == null) {
            return;
        }
        SymbolGrid grid = grids.get(pending.order.getSymbol());
        if (grid != null) {
            grid.pendingOrder = null;
            grid.levelStates.remove(pending.level);
        }
        placedTickBySymbol.remove(pending.order.getSymbol());
    }

    private PendingOrder pendingFor(Trade trade) {
        if (trade == null) {
            return null;
        }
        long orderId = -1;
        if (agentId.equals(trade.getBuyerId())) {
            orderId = trade.getBuyOrderId();
        } else if (agentId.equals(trade.getSellerId())) {
            orderId = trade.getSellOrderId();
        }
        return orderId < 0 ? null : pendingByOrderId.get(orderId);
    }

    private static double normalize(StrategyContext context, String symbol, double raw) {
        return Math.max(TradingRules.TICK_SIZE,
                TradingRules.roundToCent(context.clampToBand(symbol, raw)));
    }

    /**
     * Per-symbol grid state.
     */
    private static final class SymbolGrid {

        private final double basePrice;
        private final double maxStepPercent;
        private final double minStepPercent;
        private final int atrPeriod;
        private final double atrMultiplier;
        private final int tickMultiple;
        private final boolean adaptiveStep;
        private final Map<Integer, LevelState> levelStates = new HashMap<>();

        private double step;
        private double atr;
        private int lastTradedLevel;
        private boolean frozen;
        private PendingOrder pendingOrder;

        private SymbolGrid(double basePrice, double maxStepPercent, double minStepPercent,
                           int atrPeriod, double atrMultiplier, int tickMultiple,
                           boolean adaptiveStep) {
            this.basePrice = basePrice;
            this.maxStepPercent = maxStepPercent;
            this.minStepPercent = minStepPercent;
            this.atrPeriod = atrPeriod;
            this.atrMultiplier = atrMultiplier;
            this.tickMultiple = tickMultiple;
            this.adaptiveStep = adaptiveStep;
            this.step = TradingRules.TICK_SIZE;
            this.atr = 0.0;
            refreshSpacing(List.of());
        }

        private void refreshSpacing(List<Double> history) {
            if (frozen) {
                return;
            }
            this.atr = atrPeriod > 0 ? averageTrueRange(history, atrPeriod) : 0.0;
            double maxStep = basePrice * maxStepPercent / 100.0;
            double minStep = basePrice * minStepPercent / 100.0;
            if (!adaptiveStep) {
                this.step = Math.max(TradingRules.TICK_SIZE, maxStep);
                return;
            }
            double raw = 0.0;
            if (tickMultiple > 0) {
                raw = Math.max(raw, TradingRules.TICK_SIZE * tickMultiple);
            }
            if (atrPeriod > 0 && atrMultiplier > 0) {
                raw = Math.max(raw, atr * atrMultiplier);
            }
            double bounded = Math.min(Math.max(raw, minStep), maxStep);
            this.step = Math.max(TradingRules.TICK_SIZE, bounded);
        }

        private int levelOf(double price) {
            return (int) Math.round((price - basePrice) / step);
        }

        private double priceFor(int level) {
            return basePrice + level * step;
        }

        private boolean hasPendingOrder() {
            return pendingOrder != null;
        }
    }

    private static final class PendingOrder {
        private final Order order;
        private final int level;

        private PendingOrder(Order order, int level) {
            this.order = order;
            this.level = level;
        }
    }

    private enum LevelState {
        PENDING,
        FILLED
    }
}
