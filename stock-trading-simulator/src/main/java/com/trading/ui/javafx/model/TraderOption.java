package com.trading.ui.javafx.model;

import com.trading.config.AgentConfig;
import com.trading.model.TraderKind;

import java.util.Objects;

/**
 * Combo-box item for one trading desk.
 */
public final class TraderOption {

    private final String agentId;
    private final TraderKind kind;
    private final String strategyName;
    private final String label;

    public TraderOption(String agentId, TraderKind kind, String strategyName) {
        this.agentId = Objects.requireNonNull(agentId, "agentId");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.strategyName = strategyName == null ? "" : strategyName;
        this.label = TraderLabels.displayName(agentId, kind, this.strategyName);
    }

    public static TraderOption from(AgentConfig config) {
        return new TraderOption(config.getId(), config.getTraderKind(),
                config.getStrategyName());
    }

    public String getAgentId() {
        return agentId;
    }

    public TraderKind getKind() {
        return kind;
    }

    public String getStrategyName() {
        return strategyName;
    }

    public String getLabel() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
