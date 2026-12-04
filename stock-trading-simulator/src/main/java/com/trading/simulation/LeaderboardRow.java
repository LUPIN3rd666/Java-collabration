package com.trading.simulation;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;

import java.util.Locale;

/**
 * One line of the end-of-session ranking.
 *
 * <p>The first eight fields are the original leaderboard contract. Batch C
 * appends performance metrics and agent health at the end; the old constructor
 * remains for callers that only have the original fields and fills the new
 * fields with zeros / {@link Agent.Status#NORMAL}.</p>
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
                closedTradeCount, totalErrors, consecutiveErrors, agentStatus);
    }

    /**
     * Full constructor including the trading-desk role.
     *
     * @param traderKind role used by the GUI for filtering and labels; the
     *                   legacy constructor derives it from {@code agentType}
     */
    public LeaderboardRow(int rank, String agentId, AgentType agentType, TraderKind traderKind,
                          String strategyName,
                          double equity, double cash, double marketValue, double returnPercent,
                          double maxDrawdown, double sharpeRatio, double winRate,
                          double turnoverRate, int closedTradeCount, int totalErrors,
                          int consecutiveErrors, Agent.Status agentStatus) {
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
    }

    public LeaderboardRow withRank(int newRank) {
        return new LeaderboardRow(newRank, agentId, agentType, traderKind, strategyName,
                equity, cash, marketValue, returnPercent,
                maxDrawdown, sharpeRatio, winRate, turnoverRate,
                closedTradeCount, totalErrors, consecutiveErrors, agentStatus);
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

    @Override
    public String toString() {
        return String.format(Locale.US,
                "#%d %s (%s/%s/%s) equity=%.2f cash=%.2f shares=%.2f return=%+.2f%% "
                        + "mdd=%.4f sharpe=%.4f win=%.4f turnover=%.4f closed=%d "
                        + "errors=%d/%d status=%s",
                rank, agentId, agentType, traderKind, strategyName, equity, cash, marketValue,
                returnPercent,
                maxDrawdown, sharpeRatio, winRate, turnoverRate, closedTradeCount,
                totalErrors, consecutiveErrors, agentStatus);
    }
}
