package com.trading.simulation;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;

import java.util.Locale;

/**
 * One line of the end-of-session ranking.
 *
 * <p>The original fields remain unchanged. The excess-return fields added for
 * the benchmark/alpha report are appended at the end, along with the number of
 * executions the agent actually got: an agent with zero fills must show exactly
 * the buy-and-hold benchmark return.</p>
 */
public final class LeaderboardRow {

    private final int rank;
    private final String agentId;
    private final AgentType agentType;
    private final TraderKind traderKind;
    private final String strategyName;
    private final double equity;
    private final double cash;
    private final double marketValue;
    private final double returnPercent;

    private final double maxDrawdown;
    private final double sharpeRatio;
    private final double winRate;
    private final double turnoverRate;
    private final int closedTradeCount;
    private final int totalErrors;
    private final int consecutiveErrors;
    private final Agent.Status agentStatus;

    private final double benchmarkReturnPercent;
    private final double excessReturnPercent;
    private final int fillCount;

    /**
     * Compatibility constructor: metrics zero, status NORMAL.
     */
    public LeaderboardRow(int rank, String agentId, AgentType agentType, String strategyName,
                          double equity, double cash, double marketValue, double returnPercent) {
        this(rank, agentId, agentType, strategyName, equity, cash, marketValue, returnPercent,
                0.0, 0.0, 0.0, 0.0, 0, 0, 0, Agent.Status.NORMAL);
    }

    public LeaderboardRow(int rank, String agentId, AgentType agentType, String strategyName,
                          double equity, double cash, double marketValue, double returnPercent,
                          double maxDrawdown, double sharpeRatio, double winRate,
                          double turnoverRate, int closedTradeCount, int totalErrors,
                          int consecutiveErrors, Agent.Status agentStatus) {
        this(rank, agentId, agentType, TraderKind.defaultFor(agentType), strategyName,
                equity, cash, marketValue, returnPercent,
                maxDrawdown, sharpeRatio, winRate, turnoverRate,
                closedTradeCount, totalErrors, consecutiveErrors, agentStatus,
                returnPercent, 0.0, 0);
    }

    /**
     * Full constructor including the trading-desk role.
     */
    public LeaderboardRow(int rank, String agentId, AgentType agentType, TraderKind traderKind,
                          String strategyName,
                          double equity, double cash, double marketValue, double returnPercent,
                          double maxDrawdown, double sharpeRatio, double winRate,
                          double turnoverRate, int closedTradeCount, int totalErrors,
                          int consecutiveErrors, Agent.Status agentStatus) {
        this(rank, agentId, agentType, traderKind, strategyName,
                equity, cash, marketValue, returnPercent,
                maxDrawdown, sharpeRatio, winRate, turnoverRate,
                closedTradeCount, totalErrors, consecutiveErrors, agentStatus,
                returnPercent, 0.0, 0);
    }

    /**
     * @param benchmarkReturnPercent return of the agent's own opening basket
     *                               held unchanged
     * @param excessReturnPercent    {@code returnPercent - benchmarkReturnPercent}
     * @param fillCount              executions in which the agent participated
     */
    public LeaderboardRow(int rank, String agentId, AgentType agentType, TraderKind traderKind,
                          String strategyName,
                          double equity, double cash, double marketValue, double returnPercent,
                          double maxDrawdown, double sharpeRatio, double winRate,
                          double turnoverRate, int closedTradeCount, int totalErrors,
                          int consecutiveErrors, Agent.Status agentStatus,
                          double benchmarkReturnPercent, double excessReturnPercent,
                          int fillCount) {
        this.rank = rank;
        this.agentId = agentId;
        this.agentType = agentType;
        this.traderKind = traderKind;
        this.strategyName = strategyName;
        this.equity = equity;
        this.cash = cash;
        this.marketValue = marketValue;
        this.returnPercent = returnPercent;
        this.maxDrawdown = maxDrawdown;
        this.sharpeRatio = sharpeRatio;
        this.winRate = winRate;
        this.turnoverRate = turnoverRate;
        this.closedTradeCount = closedTradeCount;
        this.totalErrors = totalErrors;
        this.consecutiveErrors = consecutiveErrors;
        this.agentStatus = agentStatus;
        this.benchmarkReturnPercent = benchmarkReturnPercent;
        this.excessReturnPercent = excessReturnPercent;
        this.fillCount = Math.max(0, fillCount);
    }

    public LeaderboardRow withRank(int newRank) {
        return new LeaderboardRow(newRank, agentId, agentType, traderKind, strategyName,
                equity, cash, marketValue, returnPercent,
                maxDrawdown, sharpeRatio, winRate, turnoverRate,
                closedTradeCount, totalErrors, consecutiveErrors, agentStatus,
                benchmarkReturnPercent, excessReturnPercent, fillCount);
    }

    public int getRank() {
        return rank;
    }

    public String getAgentId() {
        return agentId;
    }

    public AgentType getAgentType() {
        return agentType;
    }

    public TraderKind getTraderKind() {
        return traderKind;
    }

    public String getStrategyName() {
        return strategyName;
    }

    public double getEquity() {
        return equity;
    }

    public double getCash() {
        return cash;
    }

    public double getMarketValue() {
        return marketValue;
    }

    public double getReturnPercent() {
        return returnPercent;
    }

    public double getMaxDrawdown() {
        return maxDrawdown;
    }

    public double getSharpeRatio() {
        return sharpeRatio;
    }

    public double getWinRate() {
        return winRate;
    }

    public double getTurnoverRate() {
        return turnoverRate;
    }

    public int getClosedTradeCount() {
        return closedTradeCount;
    }

    public int getTotalErrors() {
        return totalErrors;
    }

    public int getConsecutiveErrors() {
        return consecutiveErrors;
    }

    public Agent.Status getAgentStatus() {
        return agentStatus;
    }

    /**
     * @return return of the agent's opening basket if it had never traded
     */
    public double getBenchmarkReturnPercent() {
        return benchmarkReturnPercent;
    }

    /**
     * @return actual return minus the buy-and-hold benchmark, in percentage points
     */
    public double getExcessReturnPercent() {
        return excessReturnPercent;
    }

    /**
     * @return number of executions in which this agent participated
     */
    public int getFillCount() {
        return fillCount;
    }

    /**
     * @return whether the agent ever traded; a zero-fill agent is ranked last
     */
    public boolean isTraded() {
        return fillCount > 0;
    }

    @Override
    public String toString() {
        return String.format(Locale.US,
                "#%d %s (%s/%s/%s) equity=%.2f cash=%.2f shares=%.2f return=%+.2f%% "
                        + "bench=%+.2f%% excess=%+.2f%% fills=%d "
                        + "mdd=%.4f sharpe=%.4f win=%.4f turnover=%.4f closed=%d "
                        + "errors=%d/%d status=%s",
                rank, agentId, agentType, traderKind, strategyName, equity, cash, marketValue,
                returnPercent, benchmarkReturnPercent, excessReturnPercent, fillCount,
                maxDrawdown, sharpeRatio, winRate, turnoverRate, closedTradeCount,
                totalErrors, consecutiveErrors, agentStatus);
    }
}
