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
 * Simple step-grid strategy.
 *
 * <p>For every symbol the first observed price becomes the grid base. The
 * strategy then follows price movement in whole grid steps:</p>
 *
 * <ul>
 *   <li>price falls below the last traded grid level -&gt; place a BUY at the
 *       new grid line;</li>
 *   <li>price rises above the last traded grid level -&gt; place a SELL at the
 *       new grid line;</li>
 *   <li>same level, an order is resting, or the level is outside
 *       {@code maxLevels} -&gt; HOLD.</li>
 * </ul>
 *
 * <p>Only <strong>one active grid order per symbol</strong> is kept. That is a
 * deliberate safety choice: it prevents the same grid level from being stacked
 * several times while the first order is still resting. The per-level state map
 * records {@code PENDING}/{@code FILLED}; the filled level becomes the new
 * {@code lastTradedLevel}.</p>
 *
 * <p>The strategy implements {@link MatchingEngineListener} so that it can see
 * its own order accept/fill/cancel events. {@code MarketBootstrap} registers it
 * (or the enclosing {@link RiskControlWrapper} forwards the events). Without
 * that registration the strategy can still quote from context active-order
 * data, but it cannot advance its last-traded level on fills.</p>
 *
 * <p>This is a step grid, not a full pre-placed ladder. A price that jumps over
 * several levels moves to the new level in one step; the strategy does not
 * back-fill every skipped level. See
 * {@code docs/iteration-3C-grid-market-maker.md} for the boundary discussion.</p>
 */
public final class GridStrategy implements TradingStrategy, MatchingEngineListener {

    public static final String NAME = "grid";

    private final String agentId;
    private final int quantity;
    private final double stepPercent;
    private final int maxLevels;
    private final double lowerPercent;
    private final double upperPercent;

    private final Map<String, SymbolGrid> grids = new HashMap<>();
    private final Map<Long, PendingOrder> pendingByOrderId = new HashMap<>();

    @Override
    public synchronized void resetRuntimeState() {
        grids.clear();
        pendingByOrderId.clear();
    }

    /**
     * @param agentId     owner id, used to filter engine events
     * @param quantity    shares per grid order, a positive 100-share multiple
     * @param stepPercent grid spacing as a percent of the base price
     * @param maxLevels   maximum absolute level away from the base
     */
    public GridStrategy(String agentId, int quantity, double stepPercent, int maxLevels) {
        this(agentId, quantity, stepPercent, maxLevels,
                com.trading.config.StrategyParameters.DEFAULT_GRID_LOWER_PERCENT,
                com.trading.config.StrategyParameters.DEFAULT_GRID_UPPER_PERCENT);
    }

    /**
     * @param lowerPercent lower price boundary relative to the first observed
     *                     price, in [-100, 0)
     * @param upperPercent upper price boundary relative to the first observed
     *                     price, in (0, 100]
     */
    public GridStrategy(String agentId, int quantity, double stepPercent, int maxLevels,
                        double lowerPercent, double upperPercent) {
        if (agentId == null || agentId.isBlank()) {
            throw new IllegalArgumentException("Grid strategy needs an agent id.");
        }
        if (quantity < TradingRules.BUY_LOT_SIZE
                || quantity % TradingRules.BUY_LOT_SIZE != 0) {
            throw new IllegalArgumentException(
                    "Grid quantity must be a positive 100-share multiple: " + quantity);
        }
        if (!(stepPercent > 0) || stepPercent >= 100 || !Double.isFinite(stepPercent)) {
            throw new IllegalArgumentException(
                    "Grid step percent must be in (0, 100): " + stepPercent);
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
        this.agentId = agentId;
        this.quantity = quantity;
        this.stepPercent = stepPercent;
        this.maxLevels = maxLevels;
        this.lowerPercent = lowerPercent;
        this.upperPercent = upperPercent;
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

        for (String symbol : context.getSymbols()) {
            double lastPrice = context.getLastPrices().get(symbol);
            SymbolGrid grid = grids.computeIfAbsent(symbol,
                    ignored -> new SymbolGrid(lastPrice, stepPercent));

            if (grid.hasPendingOrder()) {
                holdReason = "grid " + symbol + ": order already resting";
                continue;
            }
            if (context.getActiveOrderSymbols().contains(symbol)) {
                holdReason = "grid " + symbol + ": order already resting";
                continue;
            }

            int level = grid.levelOf(lastPrice);
            if (Math.abs(level) > maxLevels) {
                holdReason = String.format(Locale.US,
                        "grid %s: level %d outside max +/-%d", symbol, level, maxLevels);
                continue;
            }
            if (level == grid.lastTradedLevel) {
                holdReason = "grid " + symbol + ": inside current grid";
                continue;
            }

            boolean buy = level < grid.lastTradedLevel;
            double price = normalize(context, symbol, grid.priceFor(level));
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

            MarketDepth depth = context.getDepth(symbol);
            if (buy) {
                if (price > lastPrice
                        || (depth.hasBestAsk() && price >= depth.getBestAsk())) {
                    holdReason = "grid " + symbol + ": buy would be aggressive";
                    continue;
                }
                double reservation = price * quantity
                        * context.getFeeSchedule().buyerReservationFactor();
                if (availableCash + 1e-9 < reservation) {
                    holdReason = "grid " + symbol + ": insufficient cash for one grid";
                    continue;
                }
                availableCash -= reservation;
            } else {
                if (price < lastPrice
                        || (depth.hasBestBid() && price <= depth.getBestBid())) {
                    holdReason = "grid " + symbol + ": sell would be aggressive";
                    continue;
                }
                if (context.getAccount().getAvailableShares(symbol) < quantity) {
                    holdReason = "grid " + symbol + ": insufficient shares for one grid";
                    continue;
                }
            }

            String rationale = String.format(Locale.US,
                    "grid %s level %d (base %.2f, step %.2f, range %.2f..%.2f) -> %s at %.2f",
                    symbol, level, grid.basePrice, grid.step,
                    lowerBound, upperBound, buy ? "BUY" : "SELL", price);
            intents.add(buy
                    ? OrderIntent.buy(symbol, price, quantity, rationale)
                    : OrderIntent.sell(symbol, price, quantity, rationale));
        }

        if (intents.isEmpty()) {
            return List.of(OrderIntent.hold(holdReason == null
                    ? "grid: no action" : holdReason));
        }
        return List.copyOf(intents);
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
        int level = grid.levelOf(order.getPrice());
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
        grid.lastTradedLevel = pending.level;
        grid.levelStates.put(pending.level, LevelState.FILLED);
        if (pending.order.getRemainingQuantity() == 0) {
            grid.pendingOrder = null;
            pendingByOrderId.remove(pending.order.getId());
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
        return Math.max(0.01,
                TradingRules.roundToCent(context.clampToBand(symbol, raw)));
    }

    /**
     * Per-symbol grid state.
     */
    private static final class SymbolGrid {

        private final double basePrice;
        private final double step;
        private final Map<Integer, LevelState> levelStates = new HashMap<>();

        private int lastTradedLevel;
        private PendingOrder pendingOrder;

        private SymbolGrid(double basePrice, double stepPercent) {
            this.basePrice = basePrice;
            this.step = Math.max(0.01, basePrice * stepPercent / 100.0);
        }

        private int levelOf(double price) {
            return (int) Math.floor((price - basePrice) / step);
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
