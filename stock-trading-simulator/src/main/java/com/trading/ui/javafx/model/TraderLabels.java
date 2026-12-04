package com.trading.ui.javafx.model;

import com.trading.model.AgentType;
import com.trading.model.TraderKind;

/**
 * Pure presentation labels shared by the leaderboard, combo boxes and tables.
 */
public final class TraderLabels {

    private TraderLabels() {
    }

    public static String kindLabel(TraderKind kind) {
        return switch (kind) {
            case MANUAL -> "人工";
            case STRATEGY -> "策略";
            case LLM -> "LLM";
        };
    }

    public static String kindLabel(AgentType type) {
        return type == AgentType.HUMAN ? "人工" : "策略";
    }

    /**
     * Translates a backend strategy name into a short Chinese label. The
     * {@code risk(...)} decorator is unwrapped and shown as a suffix.
     */
    public static String strategyLabel(String strategyName) {
        if (strategyName == null || strategyName.isBlank()) {
            return "未知策略";
        }
        String name = strategyName.trim();
        boolean risk = false;
        if (name.toLowerCase().startsWith("risk(") && name.endsWith(")")) {
            risk = true;
            name = name.substring(5, name.length() - 1).trim();
        }
        String label = switch (name.toLowerCase()) {
            case "grid" -> "网格策略";
            case "market-maker" -> "做市策略";
            case "mean-reversion" -> "均值回归";
            case "rsi" -> "RSI";
            case "momentum" -> "动量";
            case "random" -> "随机";
            default -> name;
        };
        return risk ? label + "+风控" : label;
    }

    /**
     * @return e.g. {@code TraderA [网格]} for a strategy agent
     */
    public static String displayName(String agentId, TraderKind kind, String strategyName) {
        return switch (kind) {
            case STRATEGY -> agentId + " [" + strategyLabel(strategyName) + "]";
            case MANUAL -> agentId + " [人工]";
            case LLM -> agentId + " [LLM]";
        };
    }
}
