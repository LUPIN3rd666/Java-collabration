package com.example.trading.ui;

import java.util.List;
import java.util.Map;

/**
 * UI 只读数据快照。
 */
public record MarketSnapshot(
        Map<String, Double> lastPrices,
        Map<String, List<Level>> depth,
        List<AccountRow> accounts,
        List<String> recentTrades
) {
    public record Level(double price, int qty) {}

    public record AccountRow(
            int rank, String id, String kind, boolean active,
            double cash, double equity, double returnPct,
            Map<String, Integer> holdings
    ) {}
}