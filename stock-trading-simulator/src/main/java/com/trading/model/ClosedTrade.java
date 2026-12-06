package com.trading.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One realized (closed) sell: the quantity that left a position, its
 * weighted-average entry cost and its net realized P&amp;L.
 *
 * <p>The matching engine creates one record per sell execution when the
 * seller's average cost is known. The entry price already includes the buyer's
 * historical fees (the account stores the true break-even cost), while the
 * realized P&amp;L subtracts the seller-side fees of this execution.</p>
 *
 * <p><strong>Win-rate semantics:</strong> win rate is the share of sell fills
 * whose realized P&amp;L is positive; P&amp;L is measured against the current
 * weighted-average position cost and is net of both buy-side and sell-side
 * fees. One sell fill counts as one closed trade; open positions are excluded.</p>
 */
public final class ClosedTrade {

    private final String agentId;
    private final String symbol;
    private final int quantity;
    private final double entryPrice;
    private final double exitPrice;
    private final double realizedPnl;
    private final LocalDateTime timestamp;

    public ClosedTrade(String agentId, String symbol, int quantity,
                       double entryPrice, double exitPrice, double realizedPnl,
                       LocalDateTime timestamp) {
        this.agentId = Objects.requireNonNull(agentId, "agentId");
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
        if (!(entryPrice > 0) || !Double.isFinite(entryPrice)) {
            throw new IllegalArgumentException("entryPrice must be positive: " + entryPrice);
        }
        if (!(exitPrice > 0) || !Double.isFinite(exitPrice)) {
            throw new IllegalArgumentException("exitPrice must be positive: " + exitPrice);
        }
        if (!Double.isFinite(realizedPnl)) {
            throw new IllegalArgumentException("realizedPnl must be finite: " + realizedPnl);
        }
        this.quantity = quantity;
        this.entryPrice = entryPrice;
        this.exitPrice = exitPrice;
        this.realizedPnl = realizedPnl;
        this.timestamp = timestamp == null ? LocalDateTime.now() : timestamp;
    }

    public String getAgentId() {
        return agentId;
    }

    public String getSymbol() {
        return symbol;
    }

    public int getQuantity() {
        return quantity;
    }

    public double getEntryPrice() {
        return entryPrice;
    }

    public double getExitPrice() {
        return exitPrice;
    }

    public double getRealizedPnl() {
        return realizedPnl;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    /**
     * @return {@code true} when the realized P&amp;L is strictly positive
     */
    public boolean isWinner() {
        return realizedPnl > 0;
    }

    @Override
    public String toString() {
        return agentId + " " + symbol + " " + quantity + " shares, entry=" + entryPrice
                + ", exit=" + exitPrice + ", pnl=" + realizedPnl;
    }
}
