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
 * <p>Agents are still ranked by return rate, the primary competition metric.
 * Batch C adds per-agent drawdown, Sharpe, win rate, turnover, closed-trade
 * count and the runtime HALTED/error state. All metrics come from
 * {@link MetricsCalculator}; this class only assembles the inputs.</p>
 */
public final class Leaderboard {

    private Leaderboard() {
    }

    /**
     * @return agents sorted by return rate, best first, with 1-based ranks
     */
    public static List<LeaderboardRow> rank(SimulationMarket market) {
        Map<String, Double> prices = market.getEngine().getLastPrices();
        List<Trade> trades = market.getEngine().getTrades();
        int annualizationFactor = market.getConfig().getMetricsAnnualizationFactor();
        int ticksPerDay = market.getConfig().getTicksPerDay();

        List<LeaderboardRow> rows = new ArrayList<>();

        for (Account account : market.getEngine().getAccounts()) {
            String agentId = account.getTraderId();
            Agent agent = market.getAgent(agentId);
            double equity = account.getEquity(prices);
            double cash = account.getTotalCash();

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
                    account.getReturnRate(prices),
                    metrics.getMaxDrawdown(),
                    metrics.getSharpeRatio(),
                    metrics.getWinRate(),
                    metrics.getTurnoverRate(),
                    metrics.getClosedTradeCount(),
                    agent.getTotalErrors(),
                    agent.getConsecutiveErrors(),
                    agent.getStatus()));
        }

        rows.sort(Comparator.comparingDouble(LeaderboardRow::getReturnPercent).reversed());

        List<LeaderboardRow> ranked = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            ranked.add(rows.get(i).withRank(i + 1));
        }
        return List.copyOf(ranked);
    }

    /**
     * @return number of agents of the given type
     */
    public static long count(SimulationMarket market, AgentType type) {
        return market.getAgentTypes().values().stream().filter(t -> t == type).count();
    }
}
