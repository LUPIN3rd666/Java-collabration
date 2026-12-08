package com.trading.ui.javafx.model;

import com.trading.model.TraderKind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure state of the current trader selection and the permissions/equity series
 * that follow from it. The JavaFX controllers delegate to this class, so the
 * "switch trader" behaviour is unit-testable without a toolkit.
 */
public final class TraderSwitchModel {

    private final Map<String, TraderOption> options = new LinkedHashMap<>();
    private String selectedId;

    public TraderSwitchModel(List<TraderOption> traders) {
        for (TraderOption option : traders) {
            options.put(option.getAgentId(), option);
        }
        if (!options.isEmpty()) {
            selectedId = options.keySet().iterator().next();
        }
    }

    /**
     * @throws IllegalArgumentException for an unknown trader id
     */
    public void select(String agentId) {
        if (!options.containsKey(agentId)) {
            throw new IllegalArgumentException("Unknown trader: " + agentId);
        }
        selectedId = agentId;
    }

    public void clearSelection() {
        selectedId = null;
    }

    public String getSelectedId() {
        return selectedId;
    }

    public TraderOption getSelected() {
        return selectedId == null ? null : options.get(selectedId);
    }

    public TraderKind getSelectedKind() {
        TraderOption selected = getSelected();
        return selected == null ? null : selected.getKind();
    }

    public boolean canTrade() {
        TraderKind kind = getSelectedKind();
        return kind != null && TradingPolicy.canSubmit(kind);
    }

    public boolean canConfigureStrategy() {
        TraderKind kind = getSelectedKind();
        return kind != null && TradingPolicy.canConfigureStrategy(kind);
    }

    /**
     * @return key of the equity series that follows the selected trader
     */
    public String equitySeriesKey() {
        return Objects.requireNonNull(selectedId, "no trader selected");
    }

    public Map<String, TraderOption> getOptions() {
        return Map.copyOf(options);
    }
}
