package com.trading.io;

import java.util.List;

/**
 * Frozen CSV contracts for version 6 of the output format.
 *
 * <p>Every writer takes its header from this class. Column order is part of the
 * contract: append-only consumers can rely on positions, and a schema change
 * must bump {@link #SCHEMA_VERSION}.</p>
 *
 * <p>{@code orders.csv} grew by one column, {@code rationale}, appended at the
 * end so that the first eleven columns keep their historical positions. v5 adds
 * the five per-side fee columns to {@code trades.csv}; fees are written with
 * six decimals so aggregate and per-side columns reconcile exactly. v6 appends
 * {@code benchmarkReturnPercent}, {@code excessReturnPercent}, {@code fillCount}
 * and {@code traded} to {@code leaderboard.csv}.</p>
 *
 * <p>{@code market_snapshot.csv} is written by the periodic sampler introduced
 * in iteration 4 batch B. {@code equity_curve.csv} is written by batch C as an
 * aggregate per-tick curve; its batch-A per-agent placeholder was never
 * emitted and was replaced by the final six-column layout.</p>
 */
public final class CsvSchemas {

    /** Version of the complete CSV contract. */
    public static final int SCHEMA_VERSION = 6;

    /** Order log: accepted, cancelled and rejected order events. */
    public static final List<String> ORDERS = List.of(
            "time", "event", "orderId", "trader", "symbol", "side",
            "price", "quantity", "filled", "remaining", "status", "rationale");

    /** End-of-session ranking; batch C appends metrics and agent health. */
    public static final List<String> LEADERBOARD = List.of(
            "rank", "agent", "type", "strategy", "cash", "positionsValue",
            "equity", "returnPercent", "maxDrawdown", "sharpeRatio", "winRate",
            "turnoverRate", "closedTradeCount", "totalErrors", "consecutiveErrors",
            "agentStatus", "benchmarkReturnPercent", "excessReturnPercent",
            "fillCount", "traded");

    /** One aggregated market snapshot per symbol and sampling tick. */
    public static final List<String> MARKET_SNAPSHOT = List.of(
            "tick", "timestamp", "symbol", "lastPrice",
            "totalCash", "totalPositionQty");

    /** Aggregate equity curve, one row per tick. */
    public static final List<String> EQUITY_CURVE = List.of(
            "tick", "timestamp", "totalCash", "totalMarketValue",
            "totalEquity", "totalPositionQty");

    /** Execution log, including the per-side fee breakdown. */
    public static final List<String> TRADES = List.of(
            "sequence", "tradeId", "time", "symbol", "price", "quantity",
            "notional", "commission", "stampTax", "transferFee",
            "buyer", "seller", "buyOrderId", "sellOrderId",
            "buyerCommission", "sellerCommission",
            "buyerTransferFee", "sellerTransferFee", "sellerStampTax");

    /** Exogenous events (black swans, macro shocks). */
    public static final List<String> EVENTS = List.of(
            "tick", "eventType", "symbol", "changePercent", "appliedPercent");

    /** Strategy failures, at most one row per agent and tick. */
    public static final List<String> AGENT_ERRORS = List.of(
            "tick", "agent", "exceptionType", "message",
            "consecutiveErrors", "totalErrors", "halted");

    private CsvSchemas() {
    }
}
