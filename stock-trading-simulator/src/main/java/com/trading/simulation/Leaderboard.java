package com.trading.simulation;

import com.trading.metrics.Metrics;
import com.trading.metrics.MetricsCalculator;
import com.trading.model.Account;
import com.trading.model.AgentType;
import com.trading.model.Trade;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Builds the end-of-session ranking.
 *
 * <p>Agents are ranked by <strong>excess return</strong>: the actual return minus
 * the return of holding that agent's own opening basket unchanged. This removes
 * the common market move that made every untraded account look identical. An
 * agent that never got a fill is placed after every traded agent and is labelled
 * "未交易" by the UI, because its return is pure benchmark noise rather than a
 * trading result.</p>
 */
public final class Leaderboard {

    /** Tolerance, in percentage points, for the zero-fill accounting invariant. */
    private static final double ZERO_FILL_TOLERANCE = 1e-6;

    private Leaderboard() {
    }

    /**
     * @return agents sorted by excess return, zero-fill agents last, with
     *         1-based ranks
     */
    public static List<LeaderboardRow> rank(SimulationMarket market) {
        Map<String, Double> prices = market.getEngine().getLastPrices();
        Map<String, Double> openingPrices = market.getConfig().getStocks();
        List<Trade> trades = market.getEngine().getTrades();
        int annualizationFactor = market.getConfig().getMetricsAnnualizationFactor();
        int ticksPerDay = market.getConfig().getTicksPerDay();

        List<LeaderboardRow> rows = new ArrayList<>();

        for (Account account : market.getEngine().getAccounts()) {
            String agentId = account.getTraderId();
            Agent agent = market.getAgent(agentId);
            double equity = account.getEquity(prices);
            double cash = account.getTotalCash();
            double returnPercent = account.getReturnRate(prices);
            double benchmarkPercent = benchmarkReturnPercent(
                    agent, prices, openingPrices);
            int fillCount = fillCount(trades, agentId);

            Metrics metrics = MetricsCalculator.calculate(
                    agent.getEquityHistory(),
                    market.getEngine().getClosedTrades(agentId),
                    trades,
                    agentId,
                    annualizationFactor,
                    ticksPerDay);

            rows.add(new LeaderboardRow(
                    0,
                    agentId,
                    market.getAgentType(agentId),
                    agent.getTraderKind(),
                    market.getStrategy(agentId).getName(),
                    equity,
                    cash,
                    equity - cash,
                    returnPercent,
                    metrics.getMaxDrawdown(),
                    metrics.getSharpeRatio(),
                    metrics.getWinRate(),
                    metrics.getTurnoverRate(),
                    metrics.getClosedTradeCount(),
                    agent.getTotalErrors(),
                    agent.getConsecutiveErrors(),
                    agent.getStatus(),
                    benchmarkPercent,
                    returnPercent - benchmarkPercent,
                    fillCount));
        }

        Comparator<LeaderboardRow> order = Comparator
                .comparingInt((LeaderboardRow row) -> row.isTraded() ? 0 : 1)
                .thenComparing(Comparator.comparingDouble(
                        LeaderboardRow::getExcessReturnPercent).reversed())
                .thenComparing(Comparator.comparingDouble(
                        LeaderboardRow::getReturnPercent).reversed())
                .thenComparing(LeaderboardRow::getAgentId);
        rows.sort(order);

        List<LeaderboardRow> ranked = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            ranked.add(rows.get(i).withRank(i + 1));
        }
        return List.copyOf(ranked);
    }

    /**
     * Return of the agent's opening holdings if they had never been traded,
     * relative to the agent's initial cash.
     */
    public static double benchmarkReturnPercent(Agent agent,
                                                Map<String, Double> prices,
                                                Map<String, Double> openingPrices) {
        double initialCash = agent.getConfig().getInitialCash();
        if (!(initialCash > 0)) {
            return 0.0;
        }
        double pnl = 0.0;
        for (Map.Entry<String, Integer> holding
                : agent.getConfig().getInitialHoldings().entrySet()) {
            Double open = openingPrices.get(holding.getKey());
            Double now = prices.get(holding.getKey());
            if (open == null || now == null) {
                continue;
            }
            pnl += holding.getValue() * (now - open);
        }
        return pnl / initialCash * 100.0;
    }

    /**
     * @return executions in which the agent was either the buyer or the seller
     */
    public static int fillCount(List<Trade> trades, String agentId) {
        if (trades == null || agentId == null) {
            return 0;
        }
        int count = 0;
        for (Trade trade : trades) {
            if (agentId.equals(trade.getBuyerId()) || agentId.equals(trade.getSellerId())) {
                count++;
            }
        }
        return count;
    }

    /**
     * Accounting invariant: with no fills, the only P&amp;L is the mark-to-market
     * move of the opening basket, so the reported return must equal the
     * benchmark exactly.
     *
     * @return human-readable violations; empty when the invariant holds
     */
    public static List<String> verifyZeroTradeBaseline(List<LeaderboardRow> rows) {
        List<String> violations = new ArrayList<>();
        if (rows == null) {
            return violations;
        }
        for (LeaderboardRow row : rows) {
            if (row.isTraded()) {
                continue;
            }
            double gap = Math.abs(row.getReturnPercent() - row.getBenchmarkReturnPercent());
            if (gap > ZERO_FILL_TOLERANCE) {
                violations.add(String.format(java.util.Locale.US,
                        "%s has zero fills but return %.6f%% != benchmark %.6f%% (gap %.6f)",
                        row.getAgentId(), row.getReturnPercent(),
                        row.getBenchmarkReturnPercent(), gap));
            }
        }
        return violations;
    }

    /**
     * @return number of agents of the given type
     */
    public static long count(SimulationMarket market, AgentType type) {
        return market.getAgentTypes().values().stream().filter(t -> t == type).count();
    }
}
