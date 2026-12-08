package com.trading.strategy;

import com.trading.model.MarketDepth;
import com.trading.model.TradingRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Passive market-maker strategy.
 *
 * <p>For every symbol without a resting quote, the strategy places a bid below
 * the reference (last) price and an ask above it. The configured
 * {@code spreadPercent} is the total bid-ask spread, so each side is placed
 * {@code spread/2} away from the reference. Both prices are clipped to the
 * daily band and must stay strictly passive:</p>
 *
 * <ul>
 *   <li>the bid is never at or above the current best ask;</li>
 *   <li>the ask is never at or below the current best bid.</li>
 * </ul>
 *
 * <p>This is deliberately a liquidity provider, not a taker: if the passive
 * constraints cannot be met, that side (or the whole symbol) is skipped and the
 * reason appears in the rationale.</p>
 *
 * <h2>Requoting and the global cancel switch</h2>
 * <p>{@link #shouldCancelOwnOrders(int)} returns {@code true} every
 * {@code requoteTicks} decision ticks. The runner then cancels this agent's
 * resting orders <em>before</em> building the next context, so this strategy
 * simply sees an empty active-order set and places a fresh pair.</p>
 *
 * <p>When the global {@code strategy.cancel.before.decide} switch (or a
 * per-agent override) is on, the runner already cancels every decision. In that
 * case this strategy naturally quotes again every decision; the requote
 * interval becomes irrelevant. The two mechanisms do not conflict because both
 * converge on the same "cancel, then decide" sequence.</p>
 *
 * <p>No short selling is modelled: the sell side is only quoted when the agent
 * has sellable shares. With no cash for a full 100-share buy lot, the bid side
 * is skipped.</p>
 */
public final class MarketMakerStrategy implements TradingStrategy {

    public static final String NAME = "market-maker";

    private final int quantity;
    private final double spreadPercent;
    private final int requoteTicks;

    private int lastRequoteTick = -1;

    @Override
    public synchronized void resetRuntimeState() {
        lastRequoteTick = -1;
    }

    /**
     * @param quantity     shares per side, a positive 100-share multiple
     * @param spreadPercent total bid-ask spread around the reference price
     * @param requoteTicks ticks between forced cancels; 0 disables periodic requoting
     */
    public MarketMakerStrategy(int quantity, double spreadPercent, int requoteTicks) {
        if (quantity < TradingRules.BUY_LOT_SIZE
                || quantity % TradingRules.BUY_LOT_SIZE != 0) {
            throw new IllegalArgumentException(
                    "Market-maker quantity must be a positive 100-share multiple: " + quantity);
        }
        if (!(spreadPercent > 0) || spreadPercent >= 100
                || !Double.isFinite(spreadPercent)) {
            throw new IllegalArgumentException(
                    "Market-maker spread percent must be in (0, 100): " + spreadPercent);
        }
        if (requoteTicks < 0) {
            throw new IllegalArgumentException(
                    "Market-maker requote ticks must be >= 0: " + requoteTicks);
        }
        this.quantity = quantity;
        this.spreadPercent = spreadPercent;
        this.requoteTicks = requoteTicks;
    }

    @Override
    public String getName() {
        return NAME;
    }

    /**
     * Requests a cancel-and-requote cycle every {@code requoteTicks} ticks.
     * Returning {@code false} when {@code requoteTicks == 0} lets the strategy
     * rely on the global cancel switch and on fills instead.
     */
    @Override
    public synchronized boolean shouldCancelOwnOrders(int tick) {
        if (requoteTicks <= 0) {
            return false;
        }
        if (lastRequoteTick < 0 || tick - lastRequoteTick >= requoteTicks) {
            lastRequoteTick = tick;
            return true;
        }
        return false;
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
                ? OrderIntent.hold("market-maker: no action")
                : intents.get(0);
    }

    @Override
    public List<OrderIntent> decideAll(StrategyContext context) {
        List<OrderIntent> intents = new ArrayList<>();
        String holdReason = null;
        double availableCash = context.getAccount().getAvailableCash();

        for (String symbol : context.getSymbols()) {
            if (context.getActiveOrderSymbols().contains(symbol)) {
                holdReason = "market-maker " + symbol + ": quotes already resting";
                continue;
            }

            double reference = context.getLastPrices().get(symbol);
            if (!(reference > 0)) {
                continue;
            }

            double halfSpread = spreadPercent / 200.0;
            double bid = reference * (1.0 - halfSpread);
            double ask = reference * (1.0 + halfSpread);

            MarketDepth depth = context.getDepth(symbol);
            if (depth.hasBestAsk()) {
                bid = Math.min(bid, depth.getBestAsk() - 0.01);
            }
            if (depth.hasBestBid()) {
                ask = Math.max(ask, depth.getBestBid() + 0.01);
            }

            // Stay strictly around the reference as well as passive in the book.
            bid = Math.min(bid, reference - 0.01);
            ask = Math.max(ask, reference + 0.01);

            bid = normalize(context, symbol, bid);
            ask = normalize(context, symbol, ask);

            if (bid < 0.01 || ask <= bid) {
                holdReason = "market-maker " + symbol + ": spread too narrow";
                continue;
            }
            if (bid >= reference || ask <= reference) {
                holdReason = "market-maker " + symbol
                        + ": cannot quote on both sides of the reference";
                continue;
            }
            if (depth.hasBestAsk() && bid >= depth.getBestAsk()) {
                holdReason = "market-maker " + symbol + ": bid would cross the ask";
                continue;
            }
            if (depth.hasBestBid() && ask <= depth.getBestBid()) {
                holdReason = "market-maker " + symbol + ": ask would cross the bid";
                continue;
            }

            String rationale = String.format(Locale.US,
                    "market-maker %s bid %.2f / ask %.2f (ref %.2f, spread %.2f%%)",
                    symbol, bid, ask, reference, spreadPercent);

            int buyQuantity = quantity;
            double reservation = bid * buyQuantity
                    * context.getFeeSchedule().buyerReservationFactor();
            if (availableCash + 1e-9 < reservation) {
                buyQuantity = 0;
            } else {
                availableCash -= reservation;
            }
            int sellQuantity = Math.min(quantity,
                    context.getAccount().getAvailableShares(symbol));

            if (buyQuantity > 0) {
                intents.add(OrderIntent.buy(symbol, bid, buyQuantity, rationale));
            }
            if (sellQuantity > 0) {
                intents.add(OrderIntent.sell(symbol, ask, sellQuantity, rationale));
            }
            if (buyQuantity == 0 && sellQuantity == 0) {
                holdReason = "market-maker " + symbol + ": no cash or inventory";
            }
        }

        if (intents.isEmpty()) {
            return List.of(OrderIntent.hold(holdReason == null
                    ? "market-maker: no action" : holdReason));
        }
        return List.copyOf(intents);
    }

    private static double normalize(StrategyContext context, String symbol, double raw) {
        return Math.max(0.01,
                TradingRules.roundToCent(context.clampToBand(symbol, raw)));
    }
}
